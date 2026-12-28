"""Local developer UI for Ровно. Python 3.9+, standard library only."""
import limits
import collections
import hashlib
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import threading
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from project import ROOT, HERE, CATALOG, ANCHORS, ROUTES, TIMES, read, save

OUT = ROOT / 'build' / 'studio'
KEY = Path(os.getenv('ROVNO_KEYSTORE') or ROOT/'signing/rovno.p12')
PASS = Path(os.getenv('ROVNO_PASSWORD_FILE') or KEY.with_name('password.txt'))
WIN = os.name=='nt'
EXE = '.exe' if WIN else ''
lock = threading.Lock()
token = secrets.token_urlsafe(32)
log = collections.deque(maxlen=400)
job = dict(state='idle', file='')
branches = {'parallel':'Parallel','release':'Release'}

def locate():
    home = Path.home()
    local = Path(os.getenv('LOCALAPPDATA') or home/'AppData/Local')
    program = Path(os.getenv('ProgramFiles') or 'C:/Program Files')
    java = shutil.which('java')
    jdks = [os.getenv('JAVA_HOME'), program/'Android/Android Studio/jbr',
            '/Applications/Android Studio.app/Contents/jbr/Contents/Home',
            '/opt/android-studio/jbr',Path(java).resolve().parents[1] if java else None]
    def supported(j):
        if not j or not (Path(j)/'bin'/('javac'+EXE)).exists():
            return False
        release=Path(j)/'release'
        return release.is_file() and re.search(r'(?m)^JAVA_VERSION="(17|21)[."]',release.read_text('utf-8',errors='replace'))
    jdk = next((Path(j) for j in jdks if supported(j)),None)
    props = ROOT/'local.properties'
    sdkdir = None
    if props.exists():
        match = re.search(r'(?m)^sdk\.dir\s*=\s*(.+)',props.read_text('utf-8',errors='replace'))
        if match:
            sdkdir = re.sub(r'\\([\\: ])',r'\1',match[1].strip())
    paths = [sdkdir,os.getenv('ANDROID_HOME'),os.getenv('ANDROID_SDK_ROOT'),local/'Android/Sdk',
             home/'Library/Android/sdk',home/'Android/Sdk']
    sdk = next((Path(s) for s in paths if s and (Path(s)/'platforms/android-35/android.jar').exists()),None)
    tools = sdk/'build-tools/35.0.0' if sdk else None
    if tools and not (tools/'lib/apksigner.jar').exists():
        tools = None
    return jdk,sdk,tools

def checks():
    jdk,sdk,tools = locate()
    return {'JDK 17 или 21':bool(jdk),'Android SDK 35':bool(sdk),
            'Build Tools 35.0.0':bool(tools),'Ключ релиза':KEY.is_file() and PASS.is_file()}

def say(line):
    with lock:
        log.append(line[:1000])

def build(kind, offline):
    try:
        version = read()
        jdk,sdk,tools = locate()
        if not (jdk and sdk and tools):
            raise ValueError('Проверьте JDK 17 или 21, Android SDK 35 и Build Tools 35.0.0.')
        if kind=='release' and not checks()['Ключ релиза']:
            raise ValueError('Для релиза нужны signing/rovno.p12 и signing/password.txt.')
        java = str(jdk/'bin'/('java'+EXE))
        env = dict(os.environ,JAVA_HOME=str(jdk),ANDROID_HOME=str(sdk))
        env.pop('ANDROID_SDK_ROOT',None)
        args = [java,'-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-Dstderr.encoding=UTF-8','-classpath',str(ROOT/'gradle/wrapper/gradle-wrapper.jar'),
                'org.gradle.wrapper.GradleWrapperMain',':app:assemble'+branches[kind],'--console=plain']
        if offline:
            args.append('--offline')
        say(f"Ровно {version['version']} ({version['code']}) · {kind}")
        with subprocess.Popen(args,cwd=ROOT,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,
                              text=True,encoding='utf-8',errors='replace',stdin=subprocess.DEVNULL) as proc:
            for line in proc.stdout:
                if not line.startswith(('Picked up ','NOTE: Picked up ')):
                    say(line.rstrip())
        if proc.returncode:
            if WIN and not str(ROOT).isascii():
                say(r'Если ошибка связана с путём, перенесите весь проект в C:\Dev\Rovno и заново запустите Студию.')
            raise ValueError(f'Gradle завершился с кодом {proc.returncode}. Подробности выше.')
        apkdir = ROOT / 'app/build/outputs/apk' / kind
        meta = json.loads((apkdir/'output-metadata.json').read_text('utf-8'))
        info = meta['elements'][0]
        package = 'ru.rovno.finance'+('.parallel' if kind=='parallel' else '')
        if meta['applicationId']!=package or info['versionName']!=version['version'] or info['versionCode']!=version['code']:
            raise ValueError('Версия или пакет APK не совпадают с настройками.')
        source = apkdir / info['outputFile']
        OUT.mkdir(exist_ok=True,parents=True)
        suffix = '' if kind=='release' else '-test'
        name = f"Rovno-{version['version']}-{version['code']}{suffix}"
        with tempfile.TemporaryDirectory(dir=OUT) as tmp:
            apk = Path(tmp)/'new.apk'
            signer = [java,'-jar',str(tools/'lib/apksigner.jar')]
            if kind=='release':
                say('Подпись локальным ключом…')
                password = PASS.read_text('utf-8-sig').rstrip('\r\n')
                result = subprocess.run(signer+['sign','--ks',str(KEY),'--ks-pass','stdin',
                    '--v4-signing-enabled','false','--out',str(apk),str(source)],
                    input=(password+'\n').encode(),capture_output=True,env=env)
                if result.returncode:
                    raise ValueError('Не удалось подписать APK. Проверьте ключ и пароль в папке signing.')
            else:
                shutil.copyfile(source,apk)
            if subprocess.run(signer+['verify',str(apk)],capture_output=True,env=env).returncode:
                raise ValueError('Проверка подписи APK не пройдена.')
            with apk.open('rb') as binary:
                h = hashlib.sha256()
                for block in iter(lambda:binary.read(1024*1024),b''):
                    h.update(block)
            dest = OUT/(name+'.apk')
            i=1
            while dest.exists():
                i+=1
                dest = OUT/f'{name}-{i}.apk'
            apk.replace(dest)
        say('Подпись проверена · '+dest.name)
        say('SHA-256 · '+h.hexdigest())
        with lock:
            job.update(state='done',file=dest.name)
    except Exception as e:
        say(str(e))
        with lock:
            job.update(state='error',file='')

def api(path,data):
    if path=='/init':
        return dict(data=read(),catalog=CATALOG,anchors=ANCHORS,times=TIMES,routes=ROUTES,checks=checks(),
                    params=limits.PARAMS,defaults=limits.DEFAULT,fields=limits.FIELDS,slots=limits.SLOTS,tokens=limits.TOKENS)
    if path=='/preview':
        if job['state']=='running':
            raise ValueError('Дождитесь окончания сборки')
        return limits.verify(data['limits'],locate()[0],data.get('offline') is True,data['sample'])
    if path=='/status':
        return dict(job,log=list(log))
    if path=='/folder':
        OUT.mkdir(exist_ok=True,parents=True)
        if WIN:
            os.startfile(str(OUT))
        else:
            subprocess.Popen(['open' if sys.platform=='darwin' else 'xdg-open',str(OUT)])
        return {}
    if path not in ('/save','/build'):
        raise ValueError('Нет такого действия')
    if job['state']=='running':
        raise ValueError('Дождитесь окончания сборки')
    if path=='/build' and data['kind'] not in branches:
        raise ValueError('Неизвестный тип сборки')
    rev = save(data,locate()[0])
    if path=='/build':
        job.update(state='running',file='')
        log.clear()
        threading.Thread(target=build,args=(data['kind'],data.get('offline') is True)).start()
    return {'revision':rev}

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):
        pass
    def reply(self,code,body,mime='application/json'):
        self.send_response(code)
        self.send_header('Content-Type',mime+'; charset=utf-8')
        self.send_header('Content-Length',str(len(body)))
        self.send_header('Cache-Control','no-store')
        self.send_header('X-Frame-Options','DENY')
        self.send_header('Content-Security-Policy',"default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'")
        self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        pages = {'/':('index.html','text/html'),'/ui.js':('ui.js','text/javascript'),'/limits.js':('limits.js','text/javascript'),'/ui.css':('ui.css','text/css')}
        if self.path=='/favicon.ico': return self.reply(204,b'')
        if self.path not in pages or self.headers.get('Host')!=self.server.address:
            return self.send_error(404)
        file,mime = pages[self.path]
        self.reply(200,(HERE/file).read_bytes(),mime)
    def do_POST(self):
        if (self.headers.get('Host')!=self.server.address or
            self.headers.get('Origin')!='http://'+self.server.address or
            self.headers.get('X-Studio')!=token):
            return self.send_error(403)
        try:
            size = int(self.headers.get('Content-Length',0))
            if not 0<size<=1000000:
                raise ValueError('Ошибка размера запроса')
            data = json.loads(self.rfile.read(size))
            with lock:
                result = api(self.path,data)
            self.reply(200,json.dumps(result).encode())
        except (BrokenPipeError,ConnectionResetError):
            return
        except (OSError,ValueError,TypeError,KeyError) as e:
            self.reply(400,json.dumps({'error':str(e)}).encode())

if __name__=='__main__':
    os.chdir(ROOT)
    with ThreadingHTTPServer(('127.0.0.1',0),Handler) as server:
        server.address = '127.0.0.1:'+str(server.server_port)
        url = 'http://'+server.address+'/#'+token
        print('Rovno Studio  |  Ctrl+C to quit\n'+url,flush=True)
        if '--no-browser' not in sys.argv:
            webbrowser.open(url)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
