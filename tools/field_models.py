"""Generate native Blockbench free-model rigs, textured cuboids and linear keyframes.
Run with Python 3 and Pillow from the project root. No mods or downloads needed."""
from pathlib import Path
import base64,io,json,math,random,uuid
from PIL import Image

assets=Path("src/main/resources/assets/tarkovwounds")
models=Path("blockbench")
models.mkdir(exist_ok=True)
palette=dict(zip("black iron gun steel silver shine snow gauze bone sand tan oak wood brown thread olive green sage moss pine red wine hot coral amber gold yellow blue cyan sky navy violet orange mint aqua ink white darkred glass ice deep blueink".split(),
"12191e 252f35 42505a 687782 a8bbc0 e4f5f0 faf8e7 e1dac1 c4b79a b99d72 936c49 b47842 764629 482c23 f6cf95 596640 394c36 869168 707950 233834 b62936 651b2b e5453b ff7160 dc7d24 f5ad38 f9d66d 357cb2 42bfcb 90dcf3 233956 6e5c88 f34717 82cda7 288c88 172636 ffffff 871a2a c2e7e2 6cb8db 1c4f77 18393c".split()))
# The first two strips are also sampled by the first-person wrist dressing.
atlas=Image.new("RGBA",(128,128))
rnd=random.Random(41)
def color(c,k=0):
 h=palette[c]
 return tuple(min(255,max(0,int(h[a:a+2],16)+k)) for a in (0,2,4))+(255,)
for y in range(10):
 for x in range(21):
  for off,c in [(0,'iron'),(80,'gauze')]:
   atlas.putpixel((x+off,y),color(c,rnd.choice([0,6,-7])+(-17 if y in (5,8) else 0)))

class Tile:
 def __init__(self,w,h,c):
  self.w=w;self.h=h
  self.im=Image.new("RGBA",(w,h))
  for y in range(h):
   for x in range(w):
    k=rnd.choice([-9,-5,0,0,0,4,8])
    if x==0 or y==0:k+=12
    if x==w-1 or y==h-1:k-=28
    self.im.putpixel((x,y),color(c,k))
 def r(self,x,y,w,h,c):
  if isinstance(c,str):c=color(c)
  self.im.paste(c,(x,y,x+w,y+h))
  return self
 def plus(self,x,y,c):
  return self.r(x-1,y,3,1,c).r(x,y-1,1,3,c)
 def rim(self,c):
  return self.r(0,0,self.w,1,c).r(0,self.h-1,self.w,1,c).r(0,0,1,self.h,c).r(self.w-1,0,1,self.h,c)
T=Tile
tiles={}
def patch(t):
 if isinstance(t,str):
  if t not in tiles:tiles[t]=T(3,3,t)
  t=tiles[t]
 if t not in tiles:tiles[t]=None
 return t
projects=[]
def uid(key):return str(uuid.uuid5(uuid.NAMESPACE_URL,"tarkovwounds/"+item+'/'+str(key)))
def bone(n,x=0,y=8,z=0,parent="root"):
 global current
 g=dict(name=n,origin=[x,y,z],rotation=[0,0,0],uuid=uid(n),color=len(groups)%8,children=[],export=True,visibility=True,isOpen=True)
 groups[n]=g
 if n!='root':groups[parent]['children'].append(g)
 current=n
def select(n):
 global current
 current=n
def box(n,x,y,z,w,h,d,c,front=None,top=None,back=None,bottom=None):
 a=[round(t-s/2,4) for t,s in zip((x,y,z),(w,h,d))]
 b=[round(t+s/2,4) for t,s in zip((x,y,z),(w,h,d))]
 faces={f:{"uv":patch(t or c),"texture":0} for f,t in zip(['north','south','west','east','up','down'],[back or front,front,c,c,top,bottom or top])}
 obj=dict(name=n,origin=[x,y,z],type='cube',uuid=uid('cube'+str(len(el))),box_uv=False,autouv=0,faces=faces)
 obj.update({'from':a,'to':b})
 el.append(obj);groups[current]['children'].append(obj["uuid"])
def keys(n,channel,frames,clip='use'):
 anim=animators[clip].setdefault(uid(n),{"name":n,"type":"bone","keyframes":[]})
 for t,x,y,z in frames:
  anim['keyframes'].append(dict(channel=channel,data_points=[dict(x=str(x),y=str(y),z=str(z))],uuid=uid((clip,n,channel,t)),time=round(t*dur[clip],4),interpolation='linear',color=-1))
def pos(n,*frames):keys(n,'position',frames)
def rot(n,*frames):keys(n,'rotation',frames)
zero=(0,0,0,0);end=(1,0,0,0)
def begin(id,secs,tilt=0):
 global item,groups,el,animators,dur,lean
 item=id;lean=tilt;groups={};el=[];animators={'idle':{},'use':{}};dur={'idle':3.6,'use':secs}
 bone('root')
 keys('root','position',[zero,(.5,0,.23,0),end],'idle')
 keys('root','rotation',[zero,(.25,1,2,0),(.75,-1,-2,0),end],'idle')
 rot('root',zero,(.18,9,-13,7),(.55,14,4,-5),(.83,6,12,3),end)
def finish(size=1):
 project={"meta":{"format_version":"4.10","model_format":"free","box_uv":False},"name":item,"model_identifier":"tarkovwounds:"+item,"resolution":{"width":128,"height":128},"elements":el,"outliner":[groups['root']],
 "textures":[dict(name='field_atlas.png',id='0',uuid=uid('tex'),source='',mode='bitmap',internal=True,visible=True,width=128,height=128,uv_width=128,uv_height=128)],
 "animations":[dict(uuid=uid(k),name=k,loop='loop' if k=='idle' else 'once',override=False,length=dur[k],snapping=60,animators=animators[k]) for k in ('idle','use')]}
 projects.append((item,project))
 def tr(a,b,c,y,s):return dict(rotation=[a,b,c],translation=[0,y,0],scale=[round(s,3)]*3)
 views=dict(gui=tr(18,-28,lean,0,size),ground=tr(0,0,0,3,.54),fixed=tr(0,180,0,0,.86),head=tr(0,180,0,12,.7))
 for side in ('right','left'):
  views['firstperson_'+side+'hand']=tr(8,-27,lean-9,1.1,.63*min(size,1.08))
  views['thirdperson_'+side+'hand']=tr(65,5,-8,1.9,.55)
 model=dict(parent='minecraft:builtin/entity',textures={'particle':'tarkovwounds:item/'+('medkit' if item=='training_dummy_spawn_egg' else item)},display=views)
 (assets/'models/item'/(item+'.json')).write_text(json.dumps(model,indent=2)+'\n','utf8')
 print(item,len(el))
for big in (False,True):
 begin('large_medkit' if big else 'medkit',.65)
 w=15 if big else 11
 shade,body,hi=('wine','red','hot') if big else ('pine','olive','sage')
 mid=w//2
 front=T(w,8,body).r(0,0,w,1,'black').r(0,7,w,1,shade).r(0,2,w,1,hi)
 front.r(mid-2,1,5,6,shade).r(mid-2,1,5,5,'darkred' if big else 'red').plus(mid,3,'snow')
 top=T(w,6,'iron').rim(shade)
 for x in (1,w-2):
  front.r(x,1,1,7,'iron').r(x-1,2,3,2,'gun').r(x-1,2,3,1,'silver').r(x,2,1,1,'iron')
 for i,c in enumerate(['gauze','snow','hot','snow','sky']):
  top.r(mid-4+2*i,1,1,4,c)
 if big:
  for x in (3,w-5):
   for y in (3,5):front.r(x,y,2,1,shade)
 side=T(6,8,body).r(0,0,6,1,'black').r(0,3,6,1,shade).r(0,5,6,1,shade).r(0,7,6,1,'iron')
 if big:
  sprite=Image.new('RGBA',(16,16))
  sprite.paste(front.im,(0,5))
  sprite.paste(color('red'),(0,3,15,5))
  sprite.paste(color('iron'),(5,1,10,2))
  for x in [5,9]:sprite.putpixel((x,2),color('iron'))
  sprite.save(assets/'textures/item/large_medkit.png')
 box('case',0,6.5,0,w,8,6,side,front,top,bottom=shade)
 bone('lid',0,10.5,-3)
 edge=T(w,2,body)
 for x in range(1,w,2):edge.r(x,1,1,1,hi)
 box('lid',0,11.5,0,w,2,6,body,edge,T(w,6,body).rim(shade),bottom='iron')
 handle=T(5,2,'iron').r(1,1,3,1,(0,0,0,0))
 box('handle',0,13.5,0,5,2,1,'iron',handle,'gun',bottom=handle)
 rot('lid',zero,(.23,0,0,0),(.78,-105,0,0),(.92,-94,0,0),(1,-98,0,0))
 bone('zipper',w/2-1,10,3)
 box('zipper',w/2-1,10,3.2,1,1,.4,'gold')
 pos('zipper',zero,(.29,-w+2,0,0),(1,-w+2,0,0))
 finish(.82 if big else .98)

begin('bandage',2.4,-18)
bone('roll')
cloth=T(7,8,'gauze').r(0,1,7,1,'bone').r(0,6,7,1,'bone').r(0,2,7,4,'snow').plus(3,3,'red')
core=T(7,7,'gauze').rim('snow').r(2,2,3,3,'tan').r(3,3,1,1,'brown')
box('linen roll',0,8,0,7,8,7,cloth,cloth,core)
rot('roll',zero,(.18,0,0,0),(.8,0,345,0),(1,0,360,0))
bone('gauze',3.5,8,2)
box('strip',4,8,2,1,7,.5,'bone',T(5,7,'gauze').r(0,0,5,1,'snow'))
keys(current,'scale',[(0,1,1,1),(.18,1,1,1),(.78,5,1,1),(1,1,1,1)])
finish(1.18)

begin('tourniquet',1,13)
strap=T(7,11,'iron').rim('gun').r(0,0,3,2,'hot').r(3,1,1,5,'black').r(1,6,5,4,'black').r(1,7,5,2,'snow').r(2,8,2,1,'steel').r(2,3,3,2,'steel')
box('strap',0,8,0,7,11,3,'iron',strap)
bone('windlass',0,9.5,2.5)
rod=T(11,2,'black').r(3,0,5,2,'steel').r(5,0,1,2,'red')
for x in [0,2,8,10]:rod.r(x,0,1,2,'gun')
box('rod',0,9.5,2.5,11,2,2,'gun',rod,rod)
rot(current,zero,(.2,0,0,-15),(.52,0,0,90),(.87,0,0,183),(1,0,0,180))
finish(1.06)

begin('sterile_dressing',3.2,9)
foil=T(9,10,'snow').rim('glass').plus(4,3,'red').r(1,7,7,1,'aqua').r(2,6,3,1,'steel').r(0,9,9,1,'aqua')
edge=T(9,1,'aqua')
for x in range(1,9,2):edge.r(x,0,1,1,'mint');foil.r(x,9,1,1,'mint')
sprite=Image.new('RGBA',(16,16))
sprite.paste(foil.im,(3,3))
sprite.paste(edge.im,(3,2))
sprite.save(assets/'textures/item/sterile_dressing.png')
box('foil',0,7.5,0,9,10,2,'glass',foil,'aqua')
bone('tear_strip',-4.5,12.5,0)
box('tear strip',0,13,0,9,1,2,'aqua',edge,edge)
rot(current,zero,(.24,0,0,0),(.58,0,0,36),(.86,0,0,64),end)
pos(current,zero,(.48,0,0,0),(.84,-2,1,0),end)
finish(1.07)

begin('splint',2,-20)
rail=T(2,14,'oak').r(0,0,2,1,'brown').r(0,13,2,1,'brown').r(0,3,1,3,'tan').r(1,9,1,2,'wood')
for x in (-2.5,2.5):box('rail',x,8,0,2,14,2,rail,rail,'brown')
belt=T(8,2,'gauze').r(0,1,8,1,'bone').r(5,0,2,2,'gun').r(5,0,1,1,'silver')
for i,y in enumerate((4,8,12)):
 bone('fastener_'+str(i),0,y,0)
 box('strap',0,y,0,8,2,3,'bone',belt,'gauze')
 pos(current,zero,(.08+.18*i,0,0,0),(.21+.18*i,-1.65,.25,1),(.39+.18*i,0,0,0),end)
finish(.98)

begin('surgical_kit',5,-8)
canvas=T(11,10,'olive').rim('green').r(1,6,9,1,'pine')
box('canvas',0,8,0,11,10,3,'green',canvas,'olive')
for i in range(2):
 x=i*4-2
 bone('instrument_'+str(i),x,6,2)
 tool=T(2,7,'silver').r(0,4,2,3,'navy').r(i,0,1,3,'shine')
 box('instrument',x,8.5,2,2,7,1,'steel',tool,'silver')
 pos(current,zero,(.14+i*.31,0,0,0),(.28+i*.31,0,3.3,.73),(.44+i*.31,0,0,0),end)
select('root')
pocket=T(11,5,'green').rim('pine').r(1,3,1,1,'gold').r(9,3,1,1,'gold')
for i in range(1,11,2):pocket.r(i,0,1,1,'sand')
box('pocket',0,5.5,3,11,5,1,'olive',pocket)
bone('cover',0,13,3.5)
flap=T(11,6,'olive').rim('green').r(3,0,5,5,'gauze').plus(5,2,'red')
box('flap',0,10,4,11,6,1,'green',flap,back='olive')
rot(current,zero,(.14,-108,0,0),(.85,-108,0,0),end)
finish(1)
begin('saline',4,-11)
glass=T(7,9,'glass').rim('sky').r(1,1,1,5,'shine')
box('bottle',0,7,0,7,9,6,glass,glass,'glass')
bone('fluid',0,2.5,0)
fluid=T(7,8,'ice').r(0,0,7,1,'sky').r(1,1,1,5,'glass').r(1,2,5,5,'snow').plus(3,4,'blue')
box('solution',0,6.5,0,7.04,8,6.04,'ice',fluid,'sky')
keys(current,'scale',[(0,1,1,1),(.2,1,1,1),(.84,1,.15,1),(1,1,1,1)])
select('root')
box('neck',0,12,0,3,1,3,'glass')
bone('cap',0,13.5,0)
cap=T(4,2,'blue').r(0,1,4,1,'deep')
box('cap',0,13.5,0,4,2,4,cap,cap,'blue')
rot(current,zero,(.19,0,184,0),(.84,0,184,0),end)
pos(current,zero,(.24,2,2,0),(.84,2,2,0),end)
finish(1.02)

begin('blood_bag',5,9)
bag=T(10,11,'glass').rim('silver').r(4,0,2,1,'steel').r(1,2,8,8,'shine')
box('pouch',0,8.5,0,10,11,2,'glass',bag,'silver')
for x,c in ((-2,'red'),(2,'blue')):
 plug=T(1,2,'silver').r(0,1,1,1,c)
 box('outlet',x,2,0,1,2,1,plug,plug,c)
bone('reservoir',0,4,0)
blood=T(9,9,'darkred').r(0,0,9,1,'hot').r(0,1,1,6,'red').r(1,2,6,6,'snow').plus(3,4,'red')
for x in (1,3,4,6):blood.r(x,7,1,1,'ink')
for y in (1,3,5,7):blood.r(8,y,1,1,'gauze')
box('reservoir',0,8.5,0,9,9,3,'wine',blood,'red')
keys(current,'scale',[(0,1,1,1),(.13,1,1,1),(.88,1,.17,.8),(1,1,1,1)])
finish(.98)

begin('painkiller',1.5,-14)
bottle=T(8,9,'amber').r(1,0,1,8,'gold').r(0,2,8,5,'snow').r(0,6,8,1,'navy').r(0,8,8,1,'tan')
label=T(8,9,'amber');label.im=bottle.im.copy()
label.r(2,3,2,2,'hot').r(4,3,2,2,'blue').r(2,3,1,1,'coral')
box('bottle',0,7,0,8,9,7,bottle,label,T(8,7,'gold').r(2,2,4,3,'brown'),bottom='tan')
bone('lid',0,12.5,0)
cap=T(7,2,'snow')
for x in (1,3,5):cap.r(x,0,1,2,'bone')
box('lid',0,12.5,0,7,2,6,cap,cap,'snow')
pos(current,zero,(.23,0,.56,0),(.46,4,2.8,0),(.78,4,2.8,0),end)
rot(current,zero,(.33,0,120,0),(.78,0,135,-24),end)
bone('tablet',0,11,0)
box('pill',0,11,0,1.5,.75,1,'white')
pos(current,zero,(.4,0,0,0),(.68,-1,5,1),(.86,-3.6,5,2),end)
finish(1.08)

begin('adrenaline',1,-28)
barrel=T(4,8,'gold').r(0,0,4,1,'iron').r(0,7,4,1,'gun').r(1,1,2,6,'ink').r(1,2,1,4,'mint').r(2,2,1,1,'snow').r(2,4,1,1,'snow')
box('barrel',0,7.5,0,4,8,3,'gold',barrel,'iron')
box('needle',0,2.25,0,.5,2.5,.5,'silver')
box('finger rest',0,11.5,0,6,1,3,'steel')
bone('plunger',0,12,0)
box('rod',0,13,0,1.5,2,1.5,'silver')
box('button',0,14.5,0,4,1,3,'hot')
pos(current,zero,(.31,0,0,0),(.7,0,-2,0),(.9,0,-2,0),end)
bone('safety',0,2,0)
guard=T(2,3,'orange').r(0,2,2,1,'wine')
box('guard',0,2,0,2,3,2,guard,guard,'orange')
pos(current,zero,(.24,0,-3,0),(.43,3,-4,0),(.84,3,-4,0),end)
finish(1.02)

begin('training_dummy_spawn_egg',.8)
stand=T(9,2,'iron').r(1,0,7,1,'orange')
box('stand',0,2,0,9,2,7,'iron',stand,'gun')
bone('target',0,3,0)
box('post',0,4,0,2,2,2,'steel')
vest=T(9,7,'gun').rim('iron').r(0,2,9,1,'orange').r(2,1,5,5,'orange').r(3,2,3,3,'snow').r(4,3,1,1,'red')
box('vest',0,8,0,9,6,4,'iron',vest,'gun')
bone('head',0,11,0,'target')
head=T(5,4,'steel').r(0,1,5,2,'black').r(1,1,3,1,'gold')
box('head',0,13,0,5,4,5,'steel',head,'gun',back='steel')
rot('target',zero,(.22,-25,0,0),(.54,11,0,0),(.8,-6,0,0),end)
keys('head','rotation',[zero,(.25,0,-32,0),(.66,0,30,0),end],'idle')
finish(.94)

# Sort by height and reserve a one-pixel gutter between UV islands.
x,y,line=0,11,0
for t in sorted((t for t in tiles if isinstance(t,Tile)),key=lambda t:-t.h):
 if x+t.w>128:x=0;y+=line+1;line=0
 assert y+t.h<=128
 atlas.paste(t.im,(x,y))
 tiles[t]=[x,y,x+t.w,y+t.h]
 line=max(line,t.h);x+=t.w+1
buf=io.BytesIO();atlas.save(buf,format="PNG")
(assets/'textures/item/field_atlas.png').write_bytes(buf.getvalue())
tex="data:image/png;base64,"+base64.b64encode(buf.getvalue()).decode()
for item,project in projects:
 for cube in project['elements']:
  for face in cube['faces'].values():face['uv']=tiles[face['uv']]
 project['textures'][0]['source']=tex
 (models/(item+'.bbmodel')).write_text(json.dumps(project,separators=(',',':')),'utf8')
print('Total cubes:',sum(len(p['elements']) for _,p in projects))
