#version 300 es
precision highp float;
precision highp sampler3D;
in vec2 uv; out vec4 outColor;
uniform sampler2D under,source,maskTex;
uniform sampler3D lutTex;
uniform vec2 docSize,renderSize,sourceSize,center,extent;
uniform float angle,opacity,lutStrength,lutSize;
uniform bool flipX,flipY,hasMask,hasLut;
uniform int blendMode,material,ink,photoFilter;
uniform float filterStrength;
uniform vec4 crop;
uniform vec4 surface;
uniform vec2 mesh[9];
uniform float adj[26];
uniform vec3 hsl[8];uniform vec2 grade[3];uniform vec3 curves[4];
float curve(float x,vec3 a){float p=clamp(x,0.,1.)*4.;float y0=0.,y1=clamp(.25+a.x*.25,0.,1.),y2=clamp(.5+a.y*.25,0.,1.),y3=clamp(.75+a.z*.25,0.,1.);if(p<1.)return mix(y0,y1,p);if(p<2.)return mix(y1,y2,p-1.);if(p<3.)return mix(y2,y3,p-2.);return mix(y3,1.,p-3.);}
float lum(vec3 x){return dot(x,vec3(.2126,.7152,.0722));}
vec3 straight(vec4 x){return x.a>.0001?x.rgb/x.a:vec3(0.);}
vec3 rgb2hsv(vec3 c){vec4 K=vec4(0.,-1./3.,2./3.,-1.);vec4 p=mix(vec4(c.bg,K.wz),vec4(c.gb,K.xy),step(c.b,c.g));vec4 q=mix(vec4(p.xyw,c.r),vec4(c.r,p.yzx),step(p.x,c.r));float d=q.x-min(q.w,q.y);return vec3(abs(q.z+(q.w-q.y)/(6.*d+1e-8)),d/(q.x+1e-8),q.x);}
vec3 hsv2rgb(vec3 c){vec3 p=abs(fract(c.xxx+vec3(0.,2./3.,1./3.))*6.-3.);return c.z*mix(vec3(1.),clamp(p-1.,0.,1.),c.y);}
vec4 bg(vec2 p){return texture(under,vec2(clamp(p.x,0.,1.),1.-clamp(p.y,0.,1.)));}
float signal(vec2 p){return lum(straight(bg(p)));}
vec3 src(vec2 p){return straight(texture(source,clamp(p,0.,1.)));}
float hash(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
vec2 meshOffset(vec2 p){vec2 q=clamp(p,0.,.99999)*2.;ivec2 i=ivec2(floor(q));vec2 f=fract(q);int k=i.y*3+i.x;return mix(mix(mesh[k],mesh[k+1],f.x),mix(mesh[k+3],mesh[k+4],f.x),f.y);}
vec3 blend(vec3 a,vec3 b){if(blendMode==1)return a*b;if(blendMode==2)return 1.-(1.-a)*(1.-b);if(blendMode==3)return mix(2.*a*b,1.-2.*(1.-a)*(1.-b),step(.5,a));if(blendMode==4)return (1.-2.*b)*a*a+2.*b*a;if(blendMode==5)return min(a,b);if(blendMode==6)return max(a,b);if(blendMode==7)return abs(a-b);if(blendMode==8)return min(a+b,1.);return b;}
void main(){
 vec4 back=bg(uv);vec2 p=(uv-center)*docSize;float c=cos(angle),s=sin(angle);p=vec2(c*p.x+s*p.y,-s*p.x+c*p.y)/(extent*docSize)+.5;
 p-=meshOffset(p);
 vec2 texel=1./docSize;float here=0.,low=0.,broad=0.; if(material!=0){here=signal(uv);vec2 d=vec2(3.)/docSize;low=(signal(uv+vec2(d.x,0.))+signal(uv-vec2(d.x,0.))+signal(uv+vec2(0.,d.y))+signal(uv-vec2(0.,d.y)))*.25;vec2 q=vec2(.025);broad=(signal(uv+vec2(q.x,0.))+signal(uv-vec2(q.x,0.))+signal(uv+vec2(0.,q.y))+signal(uv-vec2(0.,q.y)))*.25;}
 if(material!=0){vec2 delta=vec2(signal(uv+vec2(texel.x*2.,0.))-signal(uv-vec2(texel.x*2.,0.)),signal(uv+vec2(0.,texel.y*2.))-signal(uv-vec2(0.,texel.y*2.)));float gain=material==1?1.0:material==2?.4:material==3?.7:material==4?.2:.8;p+=delta*surface.x*.08*gain;}
 if(flipX)p.x=1.-p.x;if(flipY)p.y=1.-p.y;
 if(any(lessThan(p,crop.xy))||any(greaterThan(p,crop.zw))||any(lessThan(p,vec2(0.)))||any(greaterThan(p,vec2(1.)))){outColor=back;return;}
 vec2 originalP=p;
 if(photoFilter==18)p=mix(p,(floor(p*sourceSize/16.)+.5)*16./sourceSize,filterStrength);
 if(photoFilter==19)p=mix(p,vec2(min(p.x,1.-p.x)*2.,p.y),filterStrength);
 vec4 raw=texture(source,p);vec3 color=straight(raw);vec2 st=1./sourceSize;
 if(adj[11]>0.||adj[14]>0.||abs(adj[12])>.001){vec2 d=st*(1.+adj[14]*10.);vec3 blur=(src(p+vec2(d.x,0.))+src(p-vec2(d.x,0.))+src(p+vec2(0.,d.y))+src(p-vec2(0.,d.y)))*.25;color=mix(color,blur,adj[14]);color+=(color-blur)*(adj[11]*1.8+adj[12]*.7);}
 color*=exp2(adj[0]*2.);color+=adj[1]*.25;float y=lum(color);color+=adj[3]*.35*smoothstep(.45,1.,y)+adj[4]*.35*(1.-smoothstep(0.,.55,y))+adj[5]*.20*y+adj[6]*.20*(1.-y);color=(color-.5)*(1.+adj[2]*.85)+.5;
 color+=vec3(adj[7]*.13+adj[8]*.03,-adj[8]*.09,-adj[7]*.13+adj[8]*.03);color=(color-.5)*(1.+adj[13]*.45)+.5;
 vec3 hsv=rgb2hsv(clamp(color,0.,1.));hsv.x=fract(hsv.x+adj[10]*.5);hsv.y=clamp(hsv.y*(1.+adj[9])+adj[20]*(1.-hsv.y)*.4,0.,1.);
 for(int i=0;i<8;i++){float centers[8]=float[8](0.,.083333,.166667,.333333,.5,.666667,.75,.833333);float h=centers[i];float d=abs(hsv.x-h);float w=1.-smoothstep(.025,.15,min(d,1.-d));hsv.x=fract(hsv.x+hsl[i].x*w*.15);hsv.y=clamp(hsv.y+hsl[i].y*w*.4,0.,1.);hsv.z=clamp(hsv.z+hsl[i].z*w*.3,0.,1.);}
 color=hsv2rgb(hsv);color=vec3(curve(curve(color.r,curves[0]),curves[1]),curve(curve(color.g,curves[0]),curves[2]),curve(curve(color.b,curves[0]),curves[3]));float L=lum(color);for(int i=0;i<3;i++){float w=max(0.,1.-abs(L-float(i)*.5)*2.);color=mix(color,hsv2rgb(vec3(grade[i].x,.7,L)),w*grade[i].y*.6);}
 color=mix(color,vec3(.18)+color*.72,adj[15]);color+=(hash(floor(uv*docSize))-.5)*adj[16]*.18;color*=1.-adj[17]*smoothstep(.2,.75,length(uv-.5))*.8;
 if(adj[18]>.001)color=mix(color,vec3(step(.5,lum(color))),adj[18]);if(adj[19]>.001){float dotv=length(fract(uv*docSize/8.)-.5);color=mix(color,vec3(step(dotv,sqrt(max(0.,lum(color)))*.5)),adj[19]);}
 if(adj[23]>.001){vec3 dark=hsv2rgb(vec3(adj[24],.8,.18));vec3 light=hsv2rgb(vec3(adj[25],.6,1.));color=mix(color,mix(dark,light,clamp(lum(color),0.,1.)),adj[23]);}
 if(photoFilter!=0&&filterStrength>0.){
 vec3 fc=color;float l=lum(color);vec2 d=1./sourceSize;
 if(photoFilter==1)fc=(color-.5)*vec3(1.25,1.18,.90)+vec3(.52,.5,.46);
 else if(photoFilter==2)fc=color*vec3(1.08,1.12,.85)+vec3(.04,.024,.11);
 else if(photoFilter==3)fc=(color*(l<.5?1.25:.88)-.5)*1.3+.5;
 else if(photoFilter==4)fc=color*vec3(.90,.86,.78)+vec3(.133,.102,.086);
 else if(photoFilter==5)fc=max(vec3(.11),color*.86+vec3(.094,.094,.102));
 else if(photoFilter==6)fc=color*vec3(1.12,1.03,.88)+vec3(.047,.016,-.031);
 else if(photoFilter==7)fc=l<.5?color*vec3(.88,1.04,1.16)+vec3(0.,.031,.055):color*vec3(1.14,1.02,.86)+vec3(.039,0.,0.);
 else if(photoFilter==8)fc=vec3(l);
 else if(photoFilter==9)fc=l*vec3(1.15,.98,.78)+vec3(.094,.031,-.047);
 else if(photoFilter==10||photoFilter==13){float e=clamp(length(src(p+vec2(d.x,0.))-src(p-vec2(d.x,0.)))+length(src(p+vec2(0.,d.y))-src(p-vec2(0.,d.y))),0.,1.);fc=photoFilter==10?vec3(1.-e):e*vec3(.5,.85,1.2);}
 else if(photoFilter==11)fc=color/max(.004,l)*round(l*5.)/5.;
 else if(photoFilter==12)fc=l>.55?vec3(.96,.76,.33):(l>.31?vec3(.51,.75,.96):vec3(.10,.18,.37));
 else if(photoFilter==14)fc=1.-color;
 else if(photoFilter==15)fc=vec3(min(l*2.,1.),l>.31&&l<.78?(l-.31)*2.:.08,max(0.,1.-l*2.));
 else if(photoFilter==16)fc=mix(vec3(.078,.157,.294),vec3(.51,.75,.957),l);
 else if(photoFilter==17)fc=round(color*4.)/4.;
 else if(photoFilter==20)fc=mix(color,vec3(l),smoothstep(.25,.4,length(p-.5)));
 else if(photoFilter==21){fc=vec3(0.);float weight=0.;for(int yy=-2;yy<=2;yy++)for(int xx=-2;xx<=2;xx++){float w=exp(-float(xx*xx+yy*yy)/4.);fc+=src(p+vec2(float(xx),float(yy))*d*3.)*w;weight+=w;}fc/=weight;}
 else if(photoFilter==22){if(p.x<.045||p.x>.955||p.y<.045||p.y>.84)fc=vec3(.96,.95,.92);}
 else if(photoFilter==23){if(p.y<.09||p.y>.91)fc=vec3(.045);if((p.y<.065||p.y>.935)&&fract(p.x*12.)>.22&&fract(p.x*12.)<.78)fc=vec3(.9);}
 else if(photoFilter==24){vec2 q=max(abs(p-.5)-vec2(.42),0.);if(length(q)>.08)fc=vec3(.08);}
 else if(photoFilter==25){if(min(min(p.x,1.-p.x),min(p.y,1.-p.y))<.025)fc=vec3(1.);}
 color=mix(color,clamp(fc,0.,1.),filterStrength);
 }
 if(hasLut){vec3 q=(clamp(color,0.,1.)*(lutSize-1.)+.5)/lutSize;color=mix(color,texture(lutTex,q).rgb,lutStrength);}
 float alpha=raw.a*opacity; alpha*=mix(1.,smoothstep(0.,.5,lum(color)),adj[21]); alpha*=mix(1.,smoothstep(0.,.5,1.-lum(color)),adj[22]);if(hasMask)alpha*=texture(maskTex,p).a;
 if(material!=0){float textureSignal=clamp((here-low)*4.,-.45,.45);float shadow=clamp((here+.045)/(broad+.045),.35,1.65);float lighting=mix(1.,shadow,surface.z);color=clamp(color*lighting+textureSignal*surface.y,0.,1.);if(ink==1)alpha*=.90;if(ink==2)alpha*=smoothstep(.1,.42,hash(floor(uv*docSize)))*.65+.35;if(ink==3)color*=.88+.12*sin((uv.x+uv.y)*docSize.x*2.);float edge=min(min(p.x-crop.x,crop.z-p.x),min(p.y-crop.y,crop.w-p.y));alpha*=mix(1.,smoothstep(0.,.018,edge),surface.w);}
 color=clamp(color,0.,1.);vec3 b=straight(back);vec3 blended=mix(color,blend(b,color),back.a);outColor=vec4((1.-alpha)*back.rgb+alpha*blended,alpha+back.a*(1.-alpha));
}
