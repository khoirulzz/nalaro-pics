#version 300 es
precision highp float;
in vec2 uv;out vec4 outColor;uniform sampler2D image;uniform bool checker;
void main(){vec4 p=texture(image,vec2(uv.x,1.-uv.y));vec3 b=vec3(mix(.18,.23,mod(floor(gl_FragCoord.x/12.)+floor(gl_FragCoord.y/12.),2.)));outColor=checker?vec4(p.rgb+b*(1.-p.a),1.):p;}
