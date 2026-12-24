"""Generate Motide brand assets using Pillow; no network or font downloads required."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import re
import io
import struct
import xml.etree.ElementTree as ET
R = Path(__file__).resolve().parents[2]
SVG = R / "assets/icon.svg"
T = ET.parse(SVG).getroot()
BG, LEFT, RIGHT = (item.attrib["fill"] for item in T)
TOK = re.findall(r"[MCQLZ]|-?[0-9.]+", T[1].attrib["d"])
it = iter(TOK); pts=[]
def pt(): return complex(float(next(it)),float(next(it)))
for cmd in it:
    if cmd in ("M","L"): pts.append(pt())
    elif cmd in ("C","Q"):
        a=pts[-1]; b=pt(); c=pt(); d=pt() if cmd=="C" else None
        for i in range(1,97):
            t=i/96; s=1-t
            pts.append(s*s*a+2*s*t*b+t*t*c if d is None else s**3*a+3*s*s*t*b+3*s*t*t*c+t**3*d)
    elif cmd=="Z": pass
    else: raise ValueError(cmd)
AA=Image.Resampling.LANCZOS
def icon(size,mode="tile"):
    N=max(1024,size*3); img=Image.new("RGBA",(N,N)); draw=ImageDraw.Draw(img)
    if mode=="opaque": draw.rectangle((0,0,N,N),fill=BG)
    if mode=="tile": draw.rounded_rectangle((0,0,N-1,N-1),radius=N*23/124,fill=BG)
    k={"adaptive":0.67,"mono":0.67,"tray":1.15}.get(mode,1.0)
    for side,col in [(False,LEFT),(True,RIGHT)]:
        poly=[]
        for z in pts:
            x,y=z.real,z.imag
            if side: x,y=124-x,100-y
            poly.append(((x-62)*N*k/124+N/2,(y-50)*N*k/124+N/2))
        draw.polygon(poly,fill="white" if mode in ("mono","tray") else col)
    return img.resize((size,size),AA)

RES=R/'android/app/src/main/res'
def put(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(data.rstrip()+"\n",encoding="utf-8",newline="\n")

def vector(size,scale,mono=False):
    # 108dp adaptive canvas; the entire two-part mark lies within its 66dp safe circle.
    a,b=("#FFFFFF","#FFFFFF") if mono else (LEFT,RIGHT)
    return f'''<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp" android:viewportWidth="124" android:viewportHeight="124">
  <group android:translateY="12">
    <group android:pivotX="62" android:pivotY="50" android:scaleX="{scale}" android:scaleY="{scale}">
      <path android:fillColor="{a}" android:pathData="{T[1].attrib['d']}"/>
      <group android:pivotX="62" android:pivotY="50" android:rotation="180"><path android:fillColor="{b}" android:pathData="{T[2].attrib['d']}"/></group>
    </group>
  </group>
</vector>'''

def main():
    (R/'client/public/icon.svg').write_bytes(SVG.read_bytes())
    desktop=R/'client/src-tauri/icons'
    sizes={'32x32':32,'64x64':64,'128x128':128,'128x128@2x':256,'icon':512,'StoreLogo':50,'tray':32}
    sizes.update({f'Square{n}x{n}Logo':n for n in (30,44,71,89,107,142,150,284,310)})
    for name,size in sizes.items(): icon(size).save(desktop/(name+'.png'))
    icon(256).save(desktop/'icon.ico',sizes=[(n,n) for n in (16,24,32,48,64,256)])
    # Pillow's default ICNS writer omits native 16pt and 32pt 1x slots.
    # Encode every original Mac slot as an individual lossless PNG chunk.
    chunks=[]
    for key,n in [('icp4',16),('icp5',32),('ic07',128),('ic08',256),('ic09',512),('ic10',1024),('ic11',32),('ic12',64),('ic13',256),('ic14',512)]:
        stream=io.BytesIO()
        icon(n).save(stream,'PNG')
        data=stream.getvalue()
        chunks.append(key.encode('ascii')+struct.pack('>I',8+len(data))+data)
    data=b''.join(chunks)
    (desktop/'icon.icns').write_bytes(b'icns'+struct.pack('>I',8+len(data))+data)
    ios=R/'ios/Airhand/Assets.xcassets'
    icon(1024,'opaque').convert('RGB').save(ios/'AppIcon.appiconset/AppIcon.png')
    icon(180).save(ios/'Logo.imageset/Logo.png')
    for density,size in [('mdpi',48),('hdpi',72),('xhdpi',96),('xxhdpi',144),('xxxhdpi',192)]:
        icon(size).save(RES/f'mipmap-{density}'/'ic_launcher.png')
    drawable=RES/'drawable'
    put(drawable/'ic_launcher_background.xml',f'<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle"><solid android:color="{BG}"/></shape>')
    put(drawable/'ic_launcher_foreground.xml',vector(108,0.67))
    put(drawable/'ic_launcher_monochrome.xml',vector(108,0.67,True))
    put(drawable/'ic_stat_airhand.xml',vector(24,1.09,True))
    put(RES/'mipmap-anydpi-v26/ic_launcher.xml','''<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
  <background android:drawable="@drawable/ic_launcher_background"/>
  <foreground android:drawable="@drawable/ic_launcher_foreground"/>
  <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>
</adaptive-icon>''')
    banner=Image.new("RGBA",(960,540),BG)
    mark=icon(270,'opaque')
    banner.alpha_composite(mark,(88,135))
    draw=ImageDraw.Draw(banner)
    draw.text((389,261),"Motide",font=ImageFont.load_default(size=124),fill=RIGHT,anchor="lm",stroke_width=1)
    banner.resize((320,180),AA).convert("RGB").save(RES/"drawable-xhdpi/tv_banner.png")

if __name__=="__main__":
    main()
