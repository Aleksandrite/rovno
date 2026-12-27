// Public, upload-only receipt intake. HTTPS is terminated by Tailscale Funnel.
package main

import (
	"bytes"
	"crypto/sha256"
	"fmt"
	"image/jpeg"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

const maxPhoto = 8 << 20
const maxFiles = 10000
const maxDisk = 1 << 30

type receiver struct {
	dir     string
	mu      sync.Mutex
	reading atomic.Int32
	count   atomic.Int64
	last    time.Time
}

func newReceiver(dir string) (*receiver, error) {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil, err
	}
	s := &receiver{dir: dir}
	for _, e := range entries {
		ext := strings.ToLower(filepath.Ext(e.Name()))
		if e.Type().IsRegular() && (ext == ".jpg" || ext == ".jpeg") {
			s.count.Add(1)
		}
	}
	return s, nil
}

func (s *receiver) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	if r.Method == http.MethodGet && r.URL.RequestURI() == "/v1/count" {
		n := s.count.Load()
		w.Header().Set("X-Rovno-Count", fmt.Sprint(n))
		fmt.Fprintln(w, n)
		return
	}
	if r.Method != "POST" || r.URL.RequestURI() != "/v1/receipts" {
		w.WriteHeader(404)
		return
	}
	// This marker identifies the app protocol. It does not authenticate the sender.
	if r.Header.Get("Content-Type") != "image/jpeg" || r.Header.Get("X-Rovno-Consent") != "training-auto-v1" {
		w.WriteHeader(415)
		return
	}
	if r.ContentLength <= 0 || r.ContentLength > maxPhoto {
		w.WriteHeader(413)
		return
	}
	// Bound simultaneous uploads without reserving the single JPEG decoder
	// while a client is still sending bytes.
	if s.reading.Add(1) > 4 {
		s.reading.Add(-1)
		w.WriteHeader(429)
		return
	}
	defer s.reading.Add(-1)
	raw, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxPhoto))
	if err != nil || int64(len(raw)) != r.ContentLength {
		w.WriteHeader(400)
		return
	}
	if !s.mu.TryLock() {
		w.WriteHeader(429)
		return
	}
	defer s.mu.Unlock()
	if time.Since(s.last) < time.Second {
		w.WriteHeader(429)
		return
	}
	s.last = time.Now()
	config, err := jpeg.DecodeConfig(bytes.NewReader(raw))
	if err != nil || config.Width > 5300 || config.Height > 5300 || config.Width*config.Height > 5_000_000 {
		w.WriteHeader(422)
		return
	}
	image, err := jpeg.Decode(bytes.NewReader(raw))
	if err != nil {
		w.WriteHeader(422)
		return
	}
	// Decode and re-encode. Neither uploaded filenames nor trailing data are stored.
	var photo bytes.Buffer
	if jpeg.Encode(&photo, image, &jpeg.Options{Quality: 95}) != nil {
		w.WriteHeader(422)
		return
	}
	name := fmt.Sprintf("%x.jpg", sha256.Sum256(photo.Bytes()))
	dest := filepath.Join(s.dir, name)
	if _, err := os.Stat(dest); err == nil {
		w.Header().Set("X-Rovno-Result", "stored")
		w.WriteHeader(200)
		return
	}
	entries, err := os.ReadDir(s.dir)
	if err != nil {
		w.WriteHeader(500)
		return
	}
	used := int64(photo.Len())
	for _, e := range entries {
		if info, err := e.Info(); err == nil {
			used += info.Size()
		}
	}
	if used > maxDisk || len(entries) >= maxFiles {
		w.WriteHeader(507)
		return
	}
	f, err := os.CreateTemp(s.dir, "incoming-*.part")
	if err != nil {
		w.WriteHeader(500)
		return
	}
	defer os.Remove(f.Name())
	_, err = f.Write(photo.Bytes())
	if closeErr := f.Close(); err != nil || closeErr != nil || os.Rename(f.Name(), dest) != nil {
		w.WriteHeader(500)
		return
	}
	total := s.count.Add(1)
	fmt.Printf("Получен снимок №%d. Файл %s\n", total, name)
	w.Header().Set("X-Rovno-Result", "stored")
	w.WriteHeader(201)
}

func main() {
	base, err := os.UserConfigDir()
	if err != nil {
		log.Fatal(err)
	}
	dir := filepath.Join(base, "Rovno", "Receipts")
	if local := os.Getenv("LOCALAPPDATA"); local != "" {
		dir = filepath.Join(local, "Rovno", "Receipts")
	}
	if err = os.MkdirAll(dir, 0700); err != nil {
		log.Fatal(err)
	}
	ln, err := net.Listen("tcp4", "127.0.0.1:8787")
	if err != nil {
		log.Fatal(err)
	}
	defer ln.Close()
	fmt.Println("Ровно • Приём чеков для обучения\nПапка:", dir)
	fmt.Println("Для доступа извне запустите в отдельном окне PowerShell команду\ntailscale funnel --https=8443 8787")
	fmt.Println("Эта команда публикует приёмник в интернете. Оставьте оба окна открытыми.")
	fmt.Println("Открытый приём без приглашений. Любой, кто знает адрес, может загружать JPEG. Скачивание через этот сервис запрещено.")
	fmt.Println("Ограничения папки — 1 ГиБ и 10 000 файлов.")
	fmt.Println("Для остановки нажмите Ctrl+C сначала в окне Funnel, затем здесь.")
	s, err := newReceiver(dir)
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println("Вместе собрали", s.count.Load())
	server := http.Server{Handler: s, ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 45 * time.Second, WriteTimeout: 50 * time.Second, IdleTimeout: 10 * time.Second, MaxHeaderBytes: 8192}
	server.SetKeepAlivesEnabled(false)
	log.Fatal(server.Serve(ln))
}
