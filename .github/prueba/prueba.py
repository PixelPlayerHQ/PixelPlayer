import subprocess,time,re,traceback,xml.etree.ElementTree as E
import uiautomator2 as u2
P='com.breiner1412.pista'
def sh(c):
    try: return subprocess.run(c,shell=True,capture_output=True,text=True,timeout=60).stdout
    except subprocess.TimeoutExpired: print('TIEMPO AGOTADO',c[:80]); return ''
def adb(c): return sh('adb shell '+repr(c))
def ff(a): subprocess.run('ffmpeg -loglevel error -y '+a,shell=True,check=True)
colors=['red','blue','green','orange','purple','teal','navy','maroon']
for i in range(1,4): ff(f'-f lavfi -i testsrc=s=640x360:d=90:r=24 -f lavfi -i sine=300:d=90 -c:v libx264 -preset ultrafast -c:a aac -shortest "Cap {i}.mp4"')
for i in range(1,5): ff(f'-f lavfi -i testsrc2=s=360x640:d={8+i}:r=24 -c:v libx264 -preset ultrafast "corto{i}.mp4"')
for i,c in enumerate(colors):
    ff(f'-f lavfi -i color={c}:s=300x300 -frames:v 1 c{i}.jpg')
    ff(f'-f lavfi -i sine={300+i*40}:d=60 -i c{i}.jpg -map 0 -map 1 -c:a libmp3lame -c:v mjpeg -disposition:v attached_pic -id3v2_version 3 -metadata title="Cancion {i}" -metadata artist="Artista {i}" -metadata album="Disco {i}" m{i}.mp3')
adb('mkdir -p /sdcard/Movies/Anime /sdcard/Movies/Clips /sdcard/Music')
sh('adb push Cap*.mp4 /sdcard/Movies/Anime/; adb push corto*.mp4 /sdcard/Movies/Clips/; adb push m*.mp3 /sdcard/Music/')
adb('content call --uri content://media --method scan_volume --arg external_primary')
adb('settings put secure immersive_mode_confirmations confirmed'); adb('mkdir -p /sdcard/Pictures'); sh('adb push c1.jpg /sdcard/Pictures/'); adb('content call --uri content://media --method scan_volume --arg external_primary'); adb('settings put system system_locales es-CO; locksettings set-pin 1234')
sh('adb install -g app.apk'); adb(f'cmd locale set-app-locales {P} --locales es-CO')
adb(f'appops set {P} MANAGE_EXTERNAL_STORAGE allow; dumpsys deviceidle whitelist +{P}; logcat -c')
adb('settings put global hide_error_dialogs 1'); adb('am force-stop com.google.android.apps.nexuslauncher'); time.sleep(5)
d=u2.connect()
if d(text='Wait').exists: d(text='Wait').click()
def dump(t):
    try: x=d.dump_hierarchy()
    except Exception as e: print('SIN DUMP',e); return
    print(f'=== {t} [{d.app_current().get("activity")}] {d.window_size()}')
    for n in E.fromstring(x).iter('node'):
        s=n.get('text') or n.get('content-desc')
        if s and n.get('package')!='com.android.systemui': print('  ',s[:90].replace('\n',' / '),n.get('bounds'),'*' if n.get('clickable')=='true' else '')
def crash(t):
    l=sh('adb logcat -d -b crash')
    if 'FATAL' in l or 'ANR in' in l: print('!!! CRASH',t); print(l[:5000]); sh('adb logcat -c -b crash')
def tap(s,wait=2,timeout=6,n=0):
    fin=time.time()+timeout
    while time.time()<fin:
        for q in (dict(text=s),dict(description=s),dict(textContains=s),dict(descriptionContains=s)):
            e=d(**q)
            if e.exists: (e[n] if n else e).click(); time.sleep(wait); crash('tap '+s); return True
    print('NO ENCONTRADO:',s); return False
def step(t,f):
    try: f(); time.sleep(1); dump(t)
    except Exception: traceback.print_exc(limit=2)
    crash(t)
adb(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(8); dump('inicio')
adb('input keyevent 82'); 
for k in range(30):
    if d(text='Cortos').exists or d(description='Cortos').exists: break
    for q in (dict(textMatches='(?i)(permitir|allow|while using the app)'),dict(textMatches='(?i)(omitir.*|ahora no.*|saltar.*|no, gracias)'),dict(descriptionMatches='(?i)(siguiente|finalizar|listo|empezar|terminar.*)'),dict(textMatches='(?i)(finalizar|empezar|listo|continuar)')):
        e=d(**q)
        if e.exists: print('setup',k,q,(e.info.get('text') or e.info.get('contentDescription'))); e.click(); break
    else: dump(f'setup {k} atascado')
    time.sleep(2.5); crash('setup')
    if k%8==7: dump(f'setup {k}')
def show():
    if not d(description='Bloquear los controles').exists: d.click(.5,.25); time.sleep(.5)

tap('Todas'); tap('Cap 1.mp4',5); show(); d(description='Pausar').click(); time.sleep(1); dump('ANTES')
step('DESLIZA DERECHA',lambda:(d.swipe(.3,.45,.7,.45,.4),show()))
step('DESLIZA IZQUIERDA',lambda:(d.swipe(.6,.45,.4,.45,.4),show()))
d.touch.down(700,400); [ (d.touch.move(700+k*40,400),time.sleep(.15)) for k in range(1,16)]; time.sleep(1.5); dump('MIENTRAS DESLIZA'); d.touch.up(1300,400); time.sleep(1); dump('AL SOLTAR'); crash('desliza')
step('VOLUMEN',lambda:d.swipe(.8,.6,.8,.3,.3)); step('TOQUE',lambda:d.click(.5,.25))
d.press('back'); time.sleep(2); tap('Cortos'); d.click(.2,.35); time.sleep(3); show(); d(description='Pausar').click(); dump('CORTO ANTES')
step('CORTO DESLIZA',lambda:d.swipe(.3,.35,.7,.35,.4)); step('CORTO ARRIBA',lambda:(d.swipe(.5,.6,.5,.25,.2),time.sleep(1),show()))
print('FATALES:',sh('adb logcat -d | grep -c "FATAL EXCEPTION"'))
