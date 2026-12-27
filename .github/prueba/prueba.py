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
d=u2.connect()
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
step('VIDEOS',lambda:time.sleep(3))
step('MENU VIDEO',lambda:d(descriptionContains='Opciones de Cap').click()); d.press('back')
step('CARPETAS',lambda:tap('Carpetas')); step('CARPETA ANIME',lambda:tap('Anime'))
def show():
    if not d(description='Bloquear los controles').exists: d.click(.5,.25); time.sleep(.5)
step('REPRODUCTOR',lambda:(tap('Cap 1.mp4',5),d.click(.5,.3)))
step('VELOCIDADES',lambda:(show(),d(text='x1').click())); step('x2.5',lambda:tap('x2.5'))
def drag():
    show(); d.swipe(.3,.77,.6,.77,.5)
step('ARRASTRE BARRA',drag)
step('BRILLO',lambda:d.swipe(.2,.6,.2,.3,.3)); step('VOLUMEN',lambda:d.swipe(.8,.6,.8,.3,.3))
step('DOBLE TOQUE',lambda:d.double_click(.9,.4)); step('LLENAR',lambda:(show(),tap('Llenar la pantalla')))
step('GIRAR',lambda:(show(),tap('Girar',4),show())); step('GIRAR2',lambda:(show(),tap('Girar',4),show()))
step('BLOQUEAR',lambda:(show(),tap('Bloquear los controles'))); step('DESBLOQUEAR',lambda:(d(description='Desbloquear los controles').exists or (d.click(.5,.4),time.sleep(.5)),tap('Desbloquear los controles')))
step('SOLO AUDIO',lambda:(show(),tap('Solo audio',3))); d.press('home'); time.sleep(4)
print(sh('adb shell dumpsys media_session')[:2500]); print(sh("adb shell dumpsys activity services "+P+" | grep -E 'ServiceRecord|isForeground' "))
adb(f'am start -n {P}/com.pixel.player.video.VideoPlayerActivity'); time.sleep(3); show(); dump('VUELTA DE AUDIO'); crash('audio')
step('QUITAR SOLO AUDIO',lambda:(show(),tap('Solo audio')))
step('FLOTANTE',lambda:(show(),tap('Ventana flotante',4))); print(sh('adb shell dumpsys activity activities | grep -iE "pinned|mResumed|topResumed" | head -8'))
adb(f'am force-stop {P}'); adb(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(8)
step('VIDEOS 2',lambda:None)
step('CORTOS',lambda:tap('Cortos')); step('CORTO',lambda:(d.click(.2,.35),time.sleep(3),d.click(.5,.3)))
step('CORTO SIGUIENTE',lambda:(d.swipe(.5,.6,.5,.25,.2),time.sleep(1),d.click(.5,.3))); d.press('back'); time.sleep(2)
step('LISTAS',lambda:tap('Listas')); step('CREAR LISTA',lambda:(tap('Crear lista'),d(className='android.widget.EditText').set_text('Mi lista'),tap('Crear')))
step('HISTORIAL',lambda:tap('Historial')); step('SALIR HISTORIAL',lambda:tap('Historial'))
step('MUSICA',lambda:(tap('Música',5))); step('MUSICA BAJANDO',lambda:d.swipe(.5,.75,.5,.35,.3))
step('CANCION',lambda:(tap('Cancion 3',4)))
print(sh('adb shell dumpsys media_session | grep -A40 '+P)[:3500])
step('BUSCAR',lambda:tap('Buscar',3)); step('BUSCAR CAP',lambda:(d(className='android.widget.EditText').click(),time.sleep(1),d.send_keys('cap'),time.sleep(3),d.press('back')))
adb(f'am force-stop {P}'); adb(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(8)
tap('Más',3); tap('Colores')
step('ELEGIR IMAGEN',lambda:tap('Elegir imagen',5))
step('IMAGEN PUESTA',lambda:(d(descriptionMatches='(?i)(photo taken|foto).*').click(),time.sleep(4)))
d(description='Volver').exists and d(description='Volver').click(); time.sleep(1); tap('Videos'); dump('VIDEOS CON FONDO'); tap('Más'); d.swipe(.5,.7,.5,.3,.3)
step('ICONO',lambda:tap('Ícono con tu imagen',5)); step('ICONO ELEGIDO',lambda:(d(descriptionMatches='(?i)(photo taken|foto).*').click(),time.sleep(4))); d.press('back'); time.sleep(1)
if not d(text='Todas').exists: tap('Videos')
# boveda
tap('Videos'); tap('Todas')
step('MOVER A BOVEDA',lambda:(d(descriptionContains='Opciones de Cap 3').click(),time.sleep(1),tap('Mover a la bóveda')))
step('CONFIRMAR',lambda:(d(text='Mover a la bóveda')[1].click(),time.sleep(5)))
step('PERMITIR BORRAR',lambda:(d(textMatches='(?i)(permitir|allow)').click(),time.sleep(3)))
print('ANIME:',adb('ls -la /sdcard/Movies/Anime'))
step('BOVEDA',lambda:(tap('Más'),tap('Bóveda'))); step('ABRIR',lambda:tap('Abrir bóveda',4))
adb('input text 1234'); adb('input keyevent 66'); time.sleep(4); dump('BOVEDA ABIERTA'); crash('boveda')
step('VER EN BOVEDA',lambda:(tap('Cap 3.mp4',4),d.click(.5,.3))); d.press('back'); time.sleep(2)
step('SACAR',lambda:(tap('Sacar'),tap('Sacar de la bóveda',4,n=1))); print('PISTA:',adb('ls -la /sdcard/Movies/Pista'))
d.press('home'); time.sleep(2); adb(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(3); dump('BOVEDA TRAS SALIR')
# externo con archivo de la boveda
print(adb(f'am start -W -a android.intent.action.VIEW -d file:///data/data/{P}/files/video_vault/x.mp4 -t video/mp4 -n {P}/com.pixel.player.video.VideoPlayerActivity')); time.sleep(2); print(d.app_current()); crash('externo')
# pantalla de bloqueo
adb(f'appops set {P} SYSTEM_ALERT_WINDOW allow; am force-stop {P}'); adb(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(8)
tap('Más'); tap('Control de música'); step('ACTIVAR PANTALLA',lambda:tap('Pantalla completa al bloquear')); d.press('back'); time.sleep(1)
tap('Música',3); tap('Cancion 2',4); adb('input keyevent 223'); time.sleep(3); adb('input keyevent 224'); time.sleep(3); dump('BLOQUEO'); crash('bloqueo')
step('BLOQUEO SIGUIENTE',lambda:tap('Siguiente'))
adb(f'monkey -p {P} -c android.intent.category.LAUNCHER 1')
dump('FINAL'); print('FATALES:',sh('adb logcat -d | grep -c "FATAL EXCEPTION"'))
