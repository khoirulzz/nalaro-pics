package id.nalaro.pics

import android.content.Context
import android.graphics.*
import android.opengl.GLES30 as G
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

class GpuRenderer(private val context:Context,private val store:ProjectStore,private val report:(String)->Unit):GLSurfaceView.Renderer {
    @Volatile var document=Document()
    @Volatile var compare=false
    @Volatile var zoom=1f
    @Volatile var pan=Point(0f,0f)
    @Volatile var fit=Point(1f,1f); private set
    private var vw=1;private var vh=1;private var limit=2048
    private var composite=0;private var display=0;private var vao=0;private var vbo=0;private var fallback=0;private var fallbackLut=0
    private var failed=false;private var lastError=""
    private data class ImageTex(val name:Int,val w:Int,val h:Int)
    private val images=linkedMapOf<String,ImageTex>();private val masks=linkedMapOf<String,ImageTex>();private val luts=linkedMapOf<String,Pair<Int,Int>>()
    private data class Buffers(val f:IntArray,val t:IntArray,val w:Int,val h:Int)
    private var preview:Buffers?=null
    private val frameTasks=java.util.concurrent.ConcurrentLinkedQueue<()->Unit>()
    // queueEvent can run while GLSurfaceView is paused or before EGL is current.
    fun enqueueFrameTask(task:()->Unit){frameTasks.add(task)}
    private fun runFrameTasks(){while(true){val task=frameTasks.poll()?:break;task()}}
    private fun clearErrors(){repeat(16){if(G.glGetError()==G.GL_NO_ERROR)return}}
    private fun releaseRenderCaches(){
        G.glBindFramebuffer(G.GL_FRAMEBUFFER,0)
        preview?.let{drop(it)};preview=null
        images.values.forEach{del(it.name)};images.clear()
        masks.values.forEach{del(it.name)};masks.clear()
        luts.values.forEach{del(it.first)};luts.clear()
    }
    private val keys=listOf("exposure","brightness","contrast","highlights","shadows","whites","blacks","warmth","tint","saturation","hue","sharpness","clarity","dehaze","blur","fade","grain","vignette","threshold","halftone","vibrance","alphaBlack","alphaWhite","duotone","duoDark","duoLight")
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?){
        images.clear();masks.clear();luts.clear();preview=null;failed=false;lastError=""
        try{val lim=IntArray(1);G.glGetIntegerv(G.GL_MAX_TEXTURE_SIZE,lim,0);limit=lim[0]
            composite=program("composite.frag");display=program("display.frag")
            val ids=IntArray(1);G.glGenVertexArrays(1,ids,0);vao=ids[0];G.glBindVertexArray(vao);G.glGenBuffers(1,ids,0);vbo=ids[0];G.glBindBuffer(G.GL_ARRAY_BUFFER,vbo)
            val data=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)).apply{position(0)}
            G.glBufferData(G.GL_ARRAY_BUFFER,32,data,G.GL_STATIC_DRAW);G.glEnableVertexAttribArray(0);G.glVertexAttribPointer(0,2,G.GL_FLOAT,false,0,0);G.glBindVertexArray(0)
            val b=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);b.eraseColor(android.graphics.Color.WHITE);fallback=upload(b).name;b.recycle()
            G.glGenTextures(1,ids,0);fallbackLut=ids[0];G.glBindTexture(G.GL_TEXTURE_3D,fallbackLut);G.glTexParameteri(G.GL_TEXTURE_3D,G.GL_TEXTURE_MIN_FILTER,G.GL_LINEAR);G.glTexParameteri(G.GL_TEXTURE_3D,G.GL_TEXTURE_MAG_FILTER,G.GL_LINEAR);G.glTexImage3D(G.GL_TEXTURE_3D,0,G.GL_RGBA8,1,1,1,0,G.GL_RGBA,G.GL_UNSIGNED_BYTE,null)
        }catch(t:Throwable){failed=true;report("GPU initialization failed: ${t.message}")}
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int){vw=w.coerceAtLeast(1);vh=h.coerceAtLeast(1)}
    override fun onDrawFrame(gl:GL10?){runFrameTasks();if(failed)return;try{
        val d=document;val scale=minOf(1f, minOf(1536,limit).toFloat()/maxOf(d.width,d.height),maxOf(vw,vh).toFloat()/maxOf(d.width,d.height)*maxOf(1f,zoom))
        val longSide=minOf(maxOf(d.width,d.height),minOf(1536,limit),((maxOf(d.width,d.height)*scale/256).let{ceil(it).toInt()}*256).coerceAtLeast(256));val ratio=longSide.toFloat()/maxOf(d.width,d.height);val w=(d.width*ratio).roundToInt().coerceAtLeast(1);val h=(d.height*ratio).roundToInt().coerceAtLeast(1)
        val b=preview?.takeIf{it.w==w&&it.h==h}?:run{preview?.let{drop(it)};preview=null;makeBuffers(w,h).also{preview=it}}
        val shown=if(compare)d.copy(layers=d.layers.take(1).map{it.copy(adjustments=emptyMap(),surface=Surface(),strokes=emptyList(),lut="",filter="none",maskAsset="",raster=emptyList())}) else d
        val tex=render(shown,b,maxOf(w,h),false);G.glBindFramebuffer(G.GL_FRAMEBUFFER,0);G.glViewport(0,0,vw,vh);G.glClearColor(.055f,.06f,.07f,1f);G.glClear(G.GL_COLOR_BUFFER_BIT)
        val s=min(vw.toFloat()/d.width,vh.toFloat()/d.height);fit=Point(d.width*s,d.height*s);val dw=(fit.x*zoom).roundToInt();val dh=(fit.y*zoom).roundToInt()
        G.glViewport(((vw-dw)/2f+pan.x).roundToInt(),((vh-dh)/2f-pan.y).roundToInt(),dw,dh);G.glUseProgram(display);bind(display,"image",0,tex);G.glUniform1i(loc(display,"checker"),1);draw();G.glViewport(0,0,vw,vh)
        trim(d);lastError=""
    }catch(t:Throwable){val msg=t.message?:t.javaClass.simpleName;if(msg!=lastError){lastError=msg;report("Preview: $msg")}}}
    private fun program(frag:String):Int{
        fun compile(type:Int,path:String):Int{val id=G.glCreateShader(type);G.glShaderSource(id,context.assets.open("shaders/$path").bufferedReader().use{it.readText()});G.glCompileShader(id);val ok=IntArray(1);G.glGetShaderiv(id,G.GL_COMPILE_STATUS,ok,0);if(ok[0]==0){val m=G.glGetShaderInfoLog(id);G.glDeleteShader(id);error(m)};return id}
        val v=compile(G.GL_VERTEX_SHADER,"quad.vert");val f=compile(G.GL_FRAGMENT_SHADER,frag);val p=G.glCreateProgram();G.glAttachShader(p,v);G.glAttachShader(p,f);G.glLinkProgram(p);G.glDeleteShader(v);G.glDeleteShader(f);val ok=IntArray(1);G.glGetProgramiv(p,G.GL_LINK_STATUS,ok,0);check(ok[0]!=0){G.glGetProgramInfoLog(p)};return p
    }
    private fun loc(p:Int,n:String)=G.glGetUniformLocation(p,n)
    private fun bind(p:Int,n:String,u:Int,t:Int,target:Int=G.GL_TEXTURE_2D){G.glActiveTexture(G.GL_TEXTURE0+u);G.glBindTexture(target,t);G.glUniform1i(loc(p,n),u)}
    private fun f(n:String,x:Float)=G.glUniform1f(loc(composite,n),x)
    private fun i(n:String,x:Int)=G.glUniform1i(loc(composite,n),x)
    private fun v(n:String,x:Float,y:Float)=G.glUniform2f(loc(composite,n),x,y)
    private fun draw(){G.glBindVertexArray(vao);G.glDrawArrays(G.GL_TRIANGLE_STRIP,0,4);G.glBindVertexArray(0)}
    private fun texture():Int{G.glActiveTexture(G.GL_TEXTURE0);val a=IntArray(1);G.glGenTextures(1,a,0);G.glBindTexture(G.GL_TEXTURE_2D,a[0]);G.glTexParameteri(G.GL_TEXTURE_2D,G.GL_TEXTURE_MIN_FILTER,G.GL_LINEAR);G.glTexParameteri(G.GL_TEXTURE_2D,G.GL_TEXTURE_MAG_FILTER,G.GL_LINEAR);G.glTexParameteri(G.GL_TEXTURE_2D,G.GL_TEXTURE_WRAP_S,G.GL_CLAMP_TO_EDGE);G.glTexParameteri(G.GL_TEXTURE_2D,G.GL_TEXTURE_WRAP_T,G.GL_CLAMP_TO_EDGE);return a[0]}
    private fun checkGl(op:String){val e=G.glGetError();check(e==G.GL_NO_ERROR){"$op: OpenGL error 0x${e.toString(16)}"}}
    private fun upload(b:Bitmap):ImageTex{val t=texture();GLUtils.texImage2D(G.GL_TEXTURE_2D,0,b,0);checkGl("Upload image");return ImageTex(t,b.width,b.height)}
    private fun makeBuffers(w:Int,h:Int):Buffers{
        require(w in 1..limit&&h in 1..limit){"Image exceeds GPU texture limit $limit"}
        clearErrors()
        val f=IntArray(2);val t=IntArray(2)
        try{
            G.glGenFramebuffers(2,f,0);checkGl("Create framebuffer")
            for(k in 0..1){
                check(f[k]!=0){"GPU framebuffer unavailable"}
                t[k]=texture();check(t[k]!=0){"GPU texture unavailable"}
                G.glTexImage2D(G.GL_TEXTURE_2D,0,G.GL_RGBA8,w,h,0,G.GL_RGBA,G.GL_UNSIGNED_BYTE,null)
                checkGl("Allocate ${w}x${h} texture")
                G.glBindFramebuffer(G.GL_FRAMEBUFFER,f[k])
                G.glFramebufferTexture2D(G.GL_FRAMEBUFFER,G.GL_COLOR_ATTACHMENT0,G.GL_TEXTURE_2D,t[k],0)
                val status=G.glCheckFramebufferStatus(G.GL_FRAMEBUFFER)
                check(status==G.GL_FRAMEBUFFER_COMPLETE){"Framebuffer incomplete (0x${status.toString(16)}, ${w}x${h})"}
                checkGl("Attach framebuffer")
            }
            return Buffers(f,t,w,h)
        }catch(e:Throwable){
            G.glBindFramebuffer(G.GL_FRAMEBUFFER,0);G.glDeleteFramebuffers(2,f,0);G.glDeleteTextures(2,t,0);throw e
        }
    }
    private fun drop(b:Buffers){G.glDeleteFramebuffers(2,b.f,0);G.glDeleteTextures(2,b.t,0)}
    private fun del(t:Int){G.glDeleteTextures(1,intArrayOf(t),0)}
    private fun image(d:Document,l:Layer,maxSide:Int):ImageTex {val key="${d.id}|${l.id}|${l.asset}|${l.text}|${l.textColor}|${l.font}|${l.textTemplate}|${l.raster.hashCode()}|$maxSide";return images.getOrPut(key){val b=store.decode(d.id,l,maxSide);try{upload(b)}finally{b.recycle()}}}
    private fun mask(d:Document,l:Layer,maxSide:Int):ImageTex?{if(l.strokes.isEmpty()&&l.maskAsset.isEmpty())return null;val key="${d.id}|${l.id}|${l.strokes.hashCode()}|${l.maskAsset}|$maxSide";masks.keys.filter{it.startsWith("${d.id}|${l.id}|")&&it!=key}.toList().forEach{old->masks.remove(old)?.let{del(it.name)}};return masks.getOrPut(key){val s=min(1f,maxSide.toFloat()/max(l.sourceWidth,l.sourceHeight));val w=(l.sourceWidth*s).roundToInt().coerceAtLeast(1);val h=(l.sourceHeight*s).roundToInt().coerceAtLeast(1);val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);try{val c=Canvas(b);if(l.maskAsset.isBlank())c.drawColor(android.graphics.Color.WHITE) else {val m=BitmapFactory.decodeFile(store.asset(d.id,l.maskAsset).path)?:error("Missing mask");try{c.drawBitmap(m,null,Rect(0,0,w,h),Paint(Paint.FILTER_BITMAP_FLAG))}finally{m.recycle()}};for(st in l.strokes){val radius=st.radius*min(w,h);val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.WHITE;strokeWidth=2*radius;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;style=Paint.Style.STROKE;if(st.feather>.01f)maskFilter=BlurMaskFilter(max(.5f,radius*st.feather),BlurMaskFilter.Blur.NORMAL);if(st.mode==MaskMode.ERASE)xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_OUT)};if(st.points.size==1){p.style=Paint.Style.FILL;c.drawCircle(st.points[0].x*w,st.points[0].y*h,radius,p)}else if(st.points.isNotEmpty()){val path=Path();path.moveTo(st.points[0].x*w,st.points[0].y*h);st.points.drop(1).forEach{path.lineTo(it.x*w,it.y*h)};c.drawPath(path,p)}};upload(b)}finally{b.recycle()}}}
    private fun lut(d:Document,l:Layer):Pair<Int,Int>?{if(l.lut.isBlank())return null;val key="${d.id}|${l.lut}";return luts.getOrPut(key){val input=if(l.lut.startsWith("file:"))store.asset(d.id,l.lut.removePrefix("file:")).inputStream() else context.assets.open("luts/${l.lut}");val cube=input.bufferedReader().use{Cube.parse(it.lineSequence())};val ids=IntArray(1);G.glGenTextures(1,ids,0);G.glBindTexture(G.GL_TEXTURE_3D,ids[0]);for(p in listOf(G.GL_TEXTURE_MIN_FILTER,G.GL_TEXTURE_MAG_FILTER))G.glTexParameteri(G.GL_TEXTURE_3D,p,G.GL_LINEAR);for(p in listOf(G.GL_TEXTURE_WRAP_S,G.GL_TEXTURE_WRAP_T,G.GL_TEXTURE_WRAP_R))G.glTexParameteri(G.GL_TEXTURE_3D,p,G.GL_CLAMP_TO_EDGE);val bytes=ByteBuffer.allocateDirect(cube.rgb.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(cube.rgb).apply{position(0)};G.glTexImage3D(G.GL_TEXTURE_3D,0,G.GL_RGB16F,cube.size,cube.size,cube.size,0,G.GL_RGB,G.GL_FLOAT,bytes);checkGl("LUT upload");ids[0] to cube.size}}
    private fun render(d:Document,b:Buffers,maxSide:Int,full:Boolean):Int{G.glDisable(G.GL_BLEND);G.glBindFramebuffer(G.GL_FRAMEBUFFER,b.f[0]);G.glViewport(0,0,b.w,b.h);val a=android.graphics.Color.alpha(d.background)/255f;G.glClearColor(android.graphics.Color.red(d.background)/255f*a,android.graphics.Color.green(d.background)/255f*a,android.graphics.Color.blue(d.background)/255f*a,a);G.glClear(G.GL_COLOR_BUFFER_BIT);var k=0
        for(l in d.layers.filter{it.visible&&it.opacity>0f}){val size=if(full)max(l.sourceWidth,l.sourceHeight) else maxSide;require(size<=limit){"Layer ${l.name} exceeds GPU texture limit $limit"};val img=image(d,l,size);val mask=mask(d,l,size);val lut=lut(d,l);val n=1-k;G.glBindFramebuffer(G.GL_FRAMEBUFFER,b.f[n]);G.glViewport(0,0,b.w,b.h);G.glUseProgram(composite);bind(composite,"under",0,b.t[k]);bind(composite,"source",1,img.name);bind(composite,"maskTex",2,mask?.name?:fallback);bind(composite,"lutTex",3,lut?.first?:fallbackLut,G.GL_TEXTURE_3D)
            v("docSize",d.width.toFloat(),d.height.toFloat());v("renderSize",b.w.toFloat(),b.h.toFloat());v("sourceSize",l.sourceWidth.toFloat(),l.sourceHeight.toFloat());v("center",l.x,l.y);v("extent",l.width,l.height);f("angle",l.angle*(PI/180).toFloat());f("opacity",l.opacity);i("flipX",if(l.flipX)1 else 0);i("flipY",if(l.flipY)1 else 0);i("hasMask",if(mask!=null)1 else 0);i("hasLut",if(lut!=null)1 else 0);f("lutSize",(lut?.second?:1).toFloat());f("lutStrength",l.lutStrength);i("blendMode",l.blend.ordinal);i("photoFilter",photoFilters.indexOfFirst{it.id==l.filter}.coerceAtLeast(0));f("filterStrength",l.filterStrength);i("material",l.surface.material.ordinal);i("ink",l.surface.ink.ordinal)
            G.glUniform4fv(loc(composite,"crop"),1,l.crop.toFloatArray(),0);val s=l.surface;G.glUniform4f(loc(composite,"surface"),s.displacement,s.texture,s.light,s.edge);G.glUniform2fv(loc(composite,"mesh[0]"),9,s.mesh.flatMap{listOf(it.x,it.y)}.toFloatArray(),0)
            G.glUniform1fv(loc(composite,"adj[0]"),keys.size,keys.map{l.adjustments[it]?:0f}.toFloatArray(),0);G.glUniform3fv(loc(composite,"hsl[0]"),8,(0..7).flatMap{j->listOf("h","s","l").map{l.adjustments["hsl$j$it"]?:0f}}.toFloatArray(),0);G.glUniform2fv(loc(composite,"grade[0]"),3,(0..2).flatMap{j->listOf("h","s").map{l.adjustments["grade$j$it"]?:0f}}.toFloatArray(),0)
            G.glUniform3fv(loc(composite,"curves[0]"),4,(0..3).flatMap{j->(0..2).map{l.adjustments["curve${j}_$it"]?:0f}}.toFloatArray(),0);draw();k=n
        };checkGl("Render");return b.t[k]
    }
    private fun trim(d:Document){val ids=d.layers.map{it.id}.toSet();for(cache in listOf(images,masks)){val stale=cache.keys.filter{it.split('|').getOrNull(1)!in ids||!it.startsWith("${d.id}|")};stale.forEach{cache.remove(it)?.let{x->del(x.name)}};val maxBytes=48L*1024*1024;while(cache.size>1&&cache.values.sumOf{it.w.toLong()*it.h*4}>maxBytes){val key=cache.keys.first();cache.remove(key)?.let{del(it.name)}}};while(luts.size>8){luts.remove(luts.keys.first())?.let{del(it.first)}}}
    fun thumbnail(d:Document,maxSide:Int=256):Bitmap {check(!failed&&composite!=0);val scale=min(1f,maxSide.toFloat()/max(d.width,d.height));val b=makeBuffers((d.width*scale).roundToInt().coerceAtLeast(1),(d.height*scale).roundToInt().coerceAtLeast(1));try{val tex=render(d,b,maxSide,false);G.glBindFramebuffer(G.GL_FRAMEBUFFER,b.f[b.t.indexOf(tex)]);val buf=ByteBuffer.allocateDirect(b.w*b.h*4);G.glReadPixels(0,0,b.w,b.h,G.GL_RGBA,G.GL_UNSIGNED_BYTE,buf);checkGl("Thumbnail");val pixels=IntArray(b.w*b.h);for(y in 0 until b.h)for(x in 0 until b.w){val j=(y*b.w+x)*4;val a=buf.get(j+3).toInt() and 255;val un:(Int)->Int={k->if(a==0)0 else ((buf.get(j+k).toInt() and 255)*255/a).coerceAtMost(255)};pixels[(b.h-1-y)*b.w+x]=Color.argb(a,un(0),un(1),un(2))};return Bitmap.createBitmap(pixels,b.w,b.h,Bitmap.Config.ARGB_8888)}finally{drop(b);G.glBindFramebuffer(G.GL_FRAMEBUFFER,0)}}
    // Called only on GL thread. Explicit limits avoid silently resampling an original image.
    fun export(d:Document):Bitmap{check(!failed&&composite!=0){"GPU not ready"};check(android.opengl.EGL14.eglGetCurrentContext()!=android.opengl.EGL14.EGL_NO_CONTEXT){"GPU context is not active"};require(d.width.toLong()*d.height<=16_000_000L){"Export currently supports up to 16 MP; resize canvas first"};require(d.layers.filter{it.visible}.sumOf{it.sourceWidth.toLong()*it.sourceHeight}<=24_000_000L){"Full-resolution layers exceed current memory limit"};releaseRenderCaches();clearErrors();val b=makeBuffers(d.width,d.height)
        try{val tex=render(d,b,maxOf(d.width,d.height),true);G.glBindFramebuffer(G.GL_FRAMEBUFFER,b.f[b.t.indexOf(tex)]);val out=Bitmap.createBitmap(d.width,d.height,Bitmap.Config.ARGB_8888);try{val strip=128;val buf=ByteBuffer.allocateDirect(d.width*strip*4).order(ByteOrder.nativeOrder());val pixels=IntArray(d.width*strip);for(y in 0 until d.height step strip){val h=min(strip,d.height-y);buf.clear();G.glReadPixels(0,y,d.width,h,G.GL_RGBA,G.GL_UNSIGNED_BYTE,buf);checkGl("Read export");for(row in 0 until h)for(x in 0 until d.width){val j=(row*d.width+x)*4;val a=buf.get(j+3).toInt()and 255;val un:(Int)->Int={k->if(a==0)0 else ((buf.get(j+k).toInt()and 255)*255/a).coerceAtMost(255)};pixels[(h-1-row)*d.width+x]=android.graphics.Color.argb(a,un(0),un(1),un(2))};out.setPixels(pixels,0,d.width,0,d.height-y-h,d.width,h)};return out}catch(t:Throwable){out.recycle();throw t}
        }finally{G.glBindFramebuffer(G.GL_FRAMEBUFFER,0);drop(b);releaseRenderCaches();clearErrors()}
    }
}
