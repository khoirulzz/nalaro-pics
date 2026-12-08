"""Headless Mesa GLES3 shader compile/link check; not an Android device benchmark."""
import ctypes as C
from pathlib import Path
import os
os.environ.setdefault('EGL_PLATFORM','surfaceless')
E=C.CDLL('libEGL.so.1')
P=C.c_void_p; I=C.c_int; U=C.c_uint; S=C.c_char_p

def e(name,ret,args):
    f=getattr(E,name);f.restype=ret;f.argtypes=args;return f
get=e('eglGetDisplay',P,[P]);init=e('eglInitialize',U,[P,C.POINTER(I),C.POINTER(I)]);bind=e('eglBindAPI',U,[U]);choose=e('eglChooseConfig',U,[P,C.POINTER(I),C.POINTER(P),I,C.POINTER(I)]);ctx=e('eglCreateContext',P,[P,P,P,C.POINTER(I)]);surf=e('eglCreatePbufferSurface',P,[P,P,C.POINTER(I)]);make=e('eglMakeCurrent',U,[P,P,P,P]);proc=e('eglGetProcAddress',P,[S]);err=e('eglGetError',I,[])
d=get(None);major=I();minor=I();assert init(d,C.byref(major),C.byref(minor)),hex(err());assert bind(0x30A0)
a=(I*13)(0x3033,1,0x3040,0x40,0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3038);config=P();n=I();assert choose(d,a,C.byref(config),1,C.byref(n)) and n.value
c=ctx(d,config,None,(I*3)(0x3098,3,0x3038));s=surf(d,config,(I*5)(0x3057,64,0x3056,64,0x3038));assert c and s and make(d,s,s,c),hex(err())
def gl(name,ret,*args):
    addr=proc(name.encode());assert addr,name;return C.CFUNCTYPE(ret,*args)(addr)
string=gl('glGetString',S,U);print('GL:',string(0x1F02).decode(),string(0x1F01).decode())
create=gl('glCreateShader',U,U);source=gl('glShaderSource',None,U,I,C.POINTER(S),C.POINTER(I));compile=gl('glCompileShader',None,U);getiv=gl('glGetShaderiv',None,U,U,C.POINTER(I));log=gl('glGetShaderInfoLog',None,U,I,C.POINTER(I),P);newprogram=gl('glCreateProgram',U);attach=gl('glAttachShader',None,U,U);link=gl('glLinkProgram',None,U);piv=gl('glGetProgramiv',None,U,U,C.POINTER(I));plog=gl('glGetProgramInfoLog',None,U,I,C.POINTER(I),P)
root=Path(__file__).resolve().parents[1]/'app/src/main/assets/shaders'
def shader(file,t):
    b=(root/file).read_bytes();sh=create(t);ss=S(b);source(sh,1,C.byref(ss),None);compile(sh);v=I();getiv(sh,0x8B81,C.byref(v));buf=C.create_string_buffer(16384);log(sh,len(buf),None,buf);assert v.value, f'{file}: {buf.value.decode()}';print('PASS compile',file);return sh
v=shader('quad.vert',0x8B31)
programs={}
for name in ['composite.frag','display.frag']:
    f=shader(name,0x8B30);p=newprogram();attach(p,v);attach(p,f);link(p);vok=I();piv(p,0x8B82,C.byref(vok));b=C.create_string_buffer(16384);plog(p,len(b),None,b);assert vok.value,b.value.decode();print('PASS link',name);programs[name]=p
# Pixel smoke tests using the exact shipped composite shader.
F=C.c_float; B=C.c_ubyte
use=gl('glUseProgram',None,U);loc=gl('glGetUniformLocation',I,U,S);uniform1i=gl('glUniform1i',None,I,I);uniform1f=gl('glUniform1f',None,I,F);uniform2f=gl('glUniform2f',None,I,F,F);uniform4f=gl('glUniform4f',None,I,F,F,F,F);uniform1fv=gl('glUniform1fv',None,I,I,C.POINTER(F));uniform2fv=gl('glUniform2fv',None,I,I,C.POINTER(F));uniform3fv=gl('glUniform3fv',None,I,I,C.POINTER(F));gen=gl('glGenTextures',None,I,C.POINTER(U));active=gl('glActiveTexture',None,U);btex=gl('glBindTexture',None,U,U);param=gl('glTexParameteri',None,U,U,I);image=gl('glTexImage2D',None,U,I,I,I,I,I,U,U,P);image3=gl('glTexImage3D',None,U,I,I,I,I,I,I,U,U,P);viewport=gl('glViewport',None,I,I,I,I);gva=gl('glGenVertexArrays',None,I,C.POINTER(U));bva=gl('glBindVertexArray',None,U);gbo=gl('glGenBuffers',None,I,C.POINTER(U));bbo=gl('glBindBuffer',None,U,U);bdata=gl('glBufferData',None,U,C.c_ssize_t,P,U);enable=gl('glEnableVertexAttribArray',None,U);attrib=gl('glVertexAttribPointer',None,U,I,U,B,I,P);draw=gl('glDrawArrays',None,U,I,I);read=gl('glReadPixels',None,I,I,I,I,U,U,P);glerr=gl('glGetError',U)
p=programs['composite.frag'];use(p)
def li(n):return loc(p,n.encode())
def ui(n,x):uniform1i(li(n),x)
def uf(n,x):uniform1f(li(n),x)
def uv(n,x,y):uniform2f(li(n),x,y)
def tex(unit,data,three=False):
    t=U();gen(1,C.byref(t));active(0x84C0+unit);target=0x806F if three else 0x0DE1;btex(target,t)
    for k,v in [(0x2801,0x2601),(0x2800,0x2601),(0x2802,0x812F),(0x2803,0x812F)]:param(target,k,v)
    a=(B*len(data))(*data)
    if three:image3(target,0,0x8058,1,1,1,0,0x1908,0x1401,a)
    else:image(target,0,0x8058,64,64,0,0x1908,0x1401,a)
    return t
for i,name in enumerate(['under','source','maskTex','lutTex']):ui(name,i)
vao=U();gva(1,C.byref(vao));bva(vao);vbo=U();gbo(1,C.byref(vbo));bbo(0x8892,vbo);a=(F*8)(-1,-1,1,-1,-1,1,1,1);bdata(0x8892,32,a,0x88E4);enable(0);attrib(0,2,0x1406,0,0,None);viewport(0,0,64,64)
for n in ['docSize','sourceSize','renderSize']:uv(n,64,64)
uv('center',.5,.5);uv('extent',1,1);uf('opacity',1);uf('angle',0);uf('lutStrength',1);uf('lutSize',1);uniform4f(li('crop'),0,0,1,1);uniform4f(li('surface'),.5,.8,.9,0);uniform2fv(li('mesh[0]'),9,(F*18)());uniform1fv(li('adj[0]'),26,(F*26)());uniform3fv(li('hsl[0]'),8,(F*24)());uniform2fv(li('grade[0]'),3,(F*6)());tex(2,[255]*64*64*4);tex(3,[0,0,0,255],True)
def render(back,src,material=0,opacity=1,contrast=0):
    tex(0,back);tex(1,src);ui('material',material);uf('opacity',opacity);adj=(F*26)();adj[2]=contrast;uniform1fv(li('adj[0]'),26,adj);draw(5,0,4);out=(B*(64*64*4))();read(0,0,64,64,0x1908,0x1401,out);assert glerr()==0;return bytes(out)
def solid(r,g,b,a):return [r,g,b,a]*4096
out=render(solid(0,0,0,0),solid(100,150,200,255));assert all(abs(a-b)<=2 for a,b in zip(out[:4],(100,150,200,255))),out[:4];print('PASS neutral adjustment preserves opaque source')
out=render(solid(30,30,30,255),solid(255,255,255,255),opacity=.5);assert all(abs(a-b)<=2 for a,b in zip(out[:4],(143,143,143,255))),out[:4];print('PASS normal blend with 50% opacity')
out=render(solid(0,0,0,0),solid(64,32,16,128));assert all(abs(a-b)<=2 for a,b in zip(out[:4],(64,32,16,128))),out[:4];print('PASS premultiplied alpha preservation')
back=[]
import math
for y in range(64):
    for x in range(64):
        v=round(40+25*math.sin(x/4)+7*math.sin(y*2));back.extend([v,v,v,255])
plain=render(back,solid(230,230,230,255));surface=render(back,solid(230,230,230,255),material=1);assert max(surface[::4])-min(surface[::4])>10 and max(plain[::4])-min(plain[::4])<=2;print('PASS Fabric inherits luminance variation from background')
ui('photoFilter',8);uf('filterStrength',1);mono=render(solid(0,0,0,0),solid(100,150,200,255));assert max(mono[:3])-min(mono[:3])<=1;print('PASS black and white filter')
ui('photoFilter',14);uf('filterStrength',1);neg=render(solid(0,0,0,0),solid(100,150,200,255));assert all(abs(a-b)<=2 for a,b in zip(neg[:3],(155,105,55)));print('PASS inverse color filter')
uf('filterStrength',0);out=render(solid(0,0,0,0),solid(100,150,200,255));assert all(abs(a-b)<=2 for a,b in zip(out[:3],(100,150,200)));print('PASS zero filter intensity is neutral')
print('7 pixel smoke tests passed')
