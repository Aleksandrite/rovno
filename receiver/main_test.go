package main

import (
	"bytes"
	"image"
	"image/jpeg"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"testing"
	"time"
)

func TestIntake(t *testing.T) {
	var data bytes.Buffer
	if err := jpeg.Encode(&data, image.NewRGBA(image.Rect(0, 0, 180, 320)), nil); err != nil {
		t.Fatal(err)
	}
	data.WriteString("discard this trailer")
	s := &receiver{dir: t.TempDir()}
	request := func(method, path, consent string, body []byte, expected int) {
		t.Helper()
		s.last = time.Time{}
		r := httptest.NewRequest(method, path, bytes.NewReader(body))
		r.Header.Set("Content-Type", "image/jpeg")
		r.Header.Set("X-Rovno-Consent", consent)
		w := httptest.NewRecorder()
		s.ServeHTTP(w, r)
		if (w.Header().Get("X-Rovno-Result") == "stored") != (expected == 200 || expected == 201) {
			t.Fatal("bad acknowledgement")
		}
		if w.Code != expected {
			t.Fatalf("expected %d, got %d", expected, w.Code)
		}
	}
	const url = "/v1/receipts"
	const yes = "training-auto-v1"
	request(http.MethodGet, url, yes, nil, 404)
	request("POST", url, "training-manual-v1", data.Bytes(), 415)
	request("POST", url, "", data.Bytes(), 415)
	request("POST", url, yes, []byte("not jpeg"), 422)
	request("POST", url, yes, make([]byte, maxPhoto+1), 413)
	request("POST", url, yes, data.Bytes(), 201)
	request("POST", url, yes, data.Bytes(), 200)
	files, _ := os.ReadDir(s.dir)
	if len(files) != 1 || s.count.Load() != 1 {
		t.Fatal("duplicate saved")
	}
	restored, err := newReceiver(s.dir)
	if err != nil {
		t.Fatal(err)
	}
	count := httptest.NewRecorder()
	restored.ServeHTTP(count, httptest.NewRequest("GET", "/v1/count", nil))
	if count.Code != 200 || count.Header().Get("X-Rovno-Count") != "1" || count.Body.String() != "1\n" {
		t.Fatal("count mismatch")
	}
	raw, err := os.ReadFile(s.dir + "/" + files[0].Name())
	if err != nil || bytes.Contains(raw, []byte("discard")) {
		t.Fatal("bad output")
	}
	request("GET", "/"+files[0].Name(), yes, nil, 404)
	req := httptest.NewRequest("POST", url, bytes.NewReader(data.Bytes()))
	req.Header.Set("Content-Type", "image/jpeg")
	req.Header.Set("X-Rovno-Consent", yes)
	w := httptest.NewRecorder()
	s.last = time.Now()
	s.ServeHTTP(w, req)
	if w.Code != 429 {
		t.Fatal("missing rate limit")
	}
}

type slowBody struct{ started, release chan struct{} }

func (b slowBody) Read([]byte) (int, error) {
	close(b.started)
	<-b.release
	return 0, io.EOF
}
func TestSlowBodyDoesNotBlockAnotherUpload(t *testing.T) {
	s := &receiver{dir: t.TempDir()}
	send := func(body io.Reader, n int64) int {
		r := httptest.NewRequest("POST", "/v1/receipts", body)
		r.ContentLength = n
		r.Header.Set("Content-Type", "image/jpeg")
		r.Header.Set("X-Rovno-Consent", "training-auto-v1")
		w := httptest.NewRecorder()
		s.ServeHTTP(w, r)
		return w.Code
	}
	b := slowBody{make(chan struct{}), make(chan struct{})}
	done := make(chan int, 1)
	go func() { done <- send(b, 10) }()
	<-b.started
	var data bytes.Buffer
	jpeg.Encode(&data, image.NewRGBA(image.Rect(0, 0, 20, 20)), nil)
	status := send(&data, int64(data.Len()))
	close(b.release)
	if <-done != 400 || status != 201 {
		t.Fatalf("parallel upload: %d", status)
	}
}
