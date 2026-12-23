#!/usr/bin/env python3
"""Generate pixel-perfect 64x64 classic Minecraft skins using the project's CC0 face bases.
All combinations are pre-rendered for ordinary resource-pack compatibility and offline play.
Run from any directory; requires Pillow. No third-party downloads.
"""
from pathlib import Path
from PIL import Image, ImageDraw
ROOT=Path(__file__).resolve().parents[1]/'src/main/resources/assets/wapiticraft_musicians/textures/entity/musician'
BASES=('cyan_hoodie','rose_explorer','copper_hoodie','night_hoodie','fern_hoodie','plum_explorer','dune_explorer','lake_explorer')
# Each outfit has body colour, shadow, accent and contrasting trim.
JACKETS=(('disco','#017f8c','#064c68','#ff43a5','#f6d65d'),('glam','#a11c51','#55163d','#ffb000','#f9e6b8'),('punk','#39214f','#1d172d','#a8f42a','#ed559d'),('groove','#de7c14','#85364a','#40e0d0','#fff4bc'),('blues','#224fb0','#182f76','#8ce7ff','#f7669b'),('psyche','#8c39c9','#4a247e','#ffcb31','#62e9c1'))
PANTS=(('#252c4b','#14172b','#edebff'),('#b02655','#6b163a','#fabb44'),('#136a70','#163c52','#cce3d0'),('#473185','#261b50','#62f0bb'))
def color(c):return tuple(bytes.fromhex(c[1:]))+(255,)
def create(base,j,p,a):
 im=Image.open(ROOT/(base+'.png')).convert('RGBA'); d=ImageDraw.Draw(im)
 _,body,shadow,accent,trim=JACKETS[j]; pants,pshadow,boot=PANTS[p]
 def rect(x1,y1,x2,y2,c):d.rectangle((x1,y1,x2,y2),fill=color(c) if isinstance(c,str) else c)
 def pix(x,y,c):d.point((x,y),fill=color(c) if isinstance(c,str) else c)
 # Erase only garment overlays; retain all original face/hair and bare hand pixels.
 for r in [(0,32,56,48),(0,48,16,64),(48,48,64,64)]:im.paste((0,0,0,0),r)
 # torso top/bottom and its four lateral faces
 rect(20,16,35,19,shadow);rect(16,20,39,31,body)
 rect(16,20,19,31,shadow);rect(28,20,31,31,shadow)
 for x in (20,32):
  rect(x,20,x+7,20,trim);rect(x,30,x+7,31,shadow)
  # V-shaped lapels, contrast tee, belt and distinctive design.
  for dy in range(5):
   pix(x+min(dy,3),21+dy,accent);pix(x+7-min(dy,3),21+dy,accent)
  rect(x+3,22,x+4,29,trim if j in (1,3) else shadow)
  rect(x,29,x+7,29,trim)
  if j==0: # neon starburst
   for dx,dy in [(1,3),(2,2),(2,4),(3,3),(5,6),(6,5),(6,7),(7,6)]:pix(x+dx,20+dy,trim)
  elif j==1: # glam gold piping
   for dx in (1,6):rect(x+dx,22,x+dx,28,accent)
  elif j==2: # checkerboard punk side panels
   for yy in range(23,29):
    for dx in (0,1,6,7):
     if (dx+yy)%2==0:pix(x+dx,yy,accent)
  elif j==3: # colourful geometric band
   for dx in range(8):pix(x+dx,24+((dx+j)%3),accent)
  elif j==4: # structured vintage jacket
   for yy in (23,26,28):pix(x+2,yy,trim);pix(x+5,yy,trim)
  else: # psychedelic diagonal zigzag
   for dx in range(8):pix(x+dx,23+abs((dx%6)-3),accent);pix(x+dx,26+abs((dx%6)-3),trim)
 # both sleeves, with contrasting banding and original hand pixels retained.
 for x,y in ((40,16),(32,48)):
  rect(x+4,y,x+11,y+3,shadow);rect(x,y+4,x+15,y+12,body)
  rect(x,y+4,x+3,y+12,shadow);rect(x+8,y+4,x+11,y+12,shadow)
  rect(x,y+5,x+15,y+5,trim);rect(x,y+11,x+15,y+12,accent)
  for xx in range(x+4,x+8):pix(xx,y+8+(xx%2),trim)
 # Pants and boots: independent palette, with an asymmetrical knee stripe.
 for x,y in ((0,16),(16,48)):
  rect(x+4,y,x+11,y+3,pshadow);rect(x,y+4,x+15,y+15,pants)
  rect(x,y+4,x+3,y+12,pshadow);rect(x+8,y+4,x+11,y+12,pshadow)
  rect(x,y+13,x+15,y+15,pshadow);rect(x,y+14,x+15,y+14,boot)
  rect(x+4,y+8,x+7,y+8,accent if p%2==0 else trim)
 # Head accessories use overlay only: headband, tinted glasses or side streak.
 if a==0:
  rect(40,8,47,8,accent);rect(32,8,39,8,accent);rect(48,8,63,8,accent);pix(43,8,trim)
 elif a==1:
  rect(41,11,42,12,shadow);rect(45,11,46,12,shadow);rect(43,11,44,11,trim);pix(41,11,accent);pix(45,11,accent)
 else:
  rect(45,8,46,9,trim);pix(46,10,accent);pix(39,13,trim);pix(54,13,trim)
 return im
for base in BASES:
 for j in range(len(JACKETS)):
  for p in range(len(PANTS)):
   for a in range(3):create(base,j,p,a).save(ROOT/f'stage_{base}_j{j}_p{p}_a{a}.png',optimize=True)
print(f'{len(BASES)*len(JACKETS)*len(PANTS)*3} wardrobe combinations generated')
# Optional flat front preview; clothing selection on both faces and UVs is validated by PNG size.
if __name__=='__main__':
 import sys
 if len(sys.argv)>1:
  sheet=Image.new('RGB',(6*128,3*240),'#202535'); sd=ImageDraw.Draw(sheet)
  for j in range(6):
   for a in range(3):
    im=create(BASES[(j+a)%8],j,(j+a)%4,a);front=Image.new('RGBA',(16,32));front.paste(im.crop((8,8,16,16)),(4,0));front.alpha_composite(im.crop((40,8,48,16)),(4,0));front.paste(im.crop((20,20,28,32)),(4,8));front.paste(im.crop((44,20,48,32)),(0,8));front.paste(im.crop((36,52,40,64)),(12,8));front.paste(im.crop((4,20,8,32)),(4,20));front.paste(im.crop((20,52,24,64)),(8,20));x=j*128+16;y=a*240+12;sheet.paste(front.resize((96,192),Image.Resampling.NEAREST),(x,y),front.resize((96,192),Image.Resampling.NEAREST));sd.text((x,y+195),JACKETS[j][0],fill='white')
  sheet.save(sys.argv[1])
