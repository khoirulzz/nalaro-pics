package id.nalaro.pics

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import org.json.*
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ProjectStore(private val context:Context) {
    private val root=File(context.filesDir,"projects-v2").apply{mkdirs()}
    private fun safe(s:String)=s.also{require(it.matches(Regex("[a-zA-Z0-9_.-]+")) && it!="." && it!="..")}
    private fun dir(id:String)=File(root,safe(id)).apply{mkdirs()}
    fun asset(doc:String,name:String)=File(dir(doc),safe(name))
    fun importImage(doc:Document,uri:Uri,base:Boolean):Layer {
        val file=asset(doc.id,newId()+".image")
        try {
            context.contentResolver.openInputStream(uri)?.use{ input->file.outputStream().use{input.copyTo(it)} }?:error("Cannot read image")
            var w=0;var h=0
            if(android.os.Build.VERSION.SDK_INT>=28){
                val small=ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)){d,info,_->w=info.size.width;h=info.size.height;d.setTargetSize(1,1);d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE};small.recycle()
            } else {val o=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,o);w=o.outWidth;h=o.outHeight}
            require(w>0&&h>0){"Unsupported image"}
            val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:"Image"
            return fittedLayer(name,file.name,w,h,if(base)doc.copy(width=w,height=h) else doc,base)
        } catch(t:Throwable){file.delete();throw t}
    }
    fun importBundled(doc:Document,path:String,base:Boolean):Layer {
        require(path.startsWith("samples/")||path.startsWith("stickers/"));val f=asset(doc.id,newId()+".image")
        try{context.assets.open(path).use{input->f.outputStream().use{input.copyTo(it)}};val o=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(f.path,o);require(o.outWidth>0&&o.outHeight>0);return fittedLayer(path.substringAfterLast('/').substringBeforeLast('.').replace('_',' '),f.name,o.outWidth,o.outHeight,if(base)doc.copy(width=o.outWidth,height=o.outHeight) else doc,base)}catch(t:Throwable){f.delete();throw t}
    }
    fun saveBitmap(doc:String,b:Bitmap):String {val f=asset(doc,newId()+".png");try{f.outputStream().use{check(b.compress(Bitmap.CompressFormat.PNG,100,it))};return f.name}catch(t:Throwable){f.delete();throw t}}
    fun thumbnail(id:String)=asset(id,"thumb.png")
    fun saveThumbnail(id:String,b:Bitmap){val f=AtomicFile(thumbnail(id));val out=f.startWrite();try{check(b.compress(Bitmap.CompressFormat.PNG,100,out));f.finishWrite(out)}catch(t:Throwable){f.failWrite(out);throw t}}
    fun decode(doc:String,layer:Layer,maxSide:Int):Bitmap {
        val raw=decodeBase(doc,layer,maxSide)
        if(layer.raster.isEmpty())return raw
        return RasterTools.apply(raw,layer.raster)
    }
    private fun decodeBase(doc:String,layer:Layer,maxSide:Int):Bitmap {
        if(layer.text!=null){
            val w=layer.sourceWidth.coerceAtMost(maxSide).coerceAtLeast(1); val h=(w*layer.sourceHeight.toFloat()/layer.sourceWidth).toInt().coerceIn(1,maxSide)
            return Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also{ b->
                val c=Canvas(b);val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=layer.textColor;textAlign=Paint.Align.CENTER;textSize=h*.70f;typeface=runCatching{Typeface.createFromAsset(context.assets,"fonts/${safe(layer.font)}")}.getOrDefault(Typeface.DEFAULT_BOLD)}
                TextDecor.draw(c,layer.textTemplate,w,h,layer.textColor);val lines=layer.text.split('\n');p.textSize=h*(if(layer.textTemplate=="none") .76f else .48f)/lines.size;val widest=lines.maxOfOrNull{p.measureText(it)}?:1f;if(widest>w*.94f)p.textSize*=w*.94f/widest
                val step=p.textSize*1.12f; val y0=h/2f-(p.ascent()+p.descent())/2f-(lines.size-1)*step/2; lines.forEachIndexed{i,s->c.drawText(s,w/2f,y0+i*step,p)}
            }
        }
        val f=asset(doc,layer.asset)
        if(android.os.Build.VERSION.SDK_INT>=28){return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)){d,info,_->d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE;d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));val s=minOf(1f,maxSide.toFloat()/maxOf(info.size.width,info.size.height));d.setTargetSize((info.size.width*s).toInt().coerceAtLeast(1),(info.size.height*s).toInt().coerceAtLeast(1))}}
        val o=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(f.path,o);var sample=1;while(maxOf(o.outWidth,o.outHeight)/sample>maxSide)sample*=2
        return BitmapFactory.decodeFile(f.path,BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888})?:error("Cannot decode image")
    }
    @Synchronized fun save(d:Document){ val f=AtomicFile(File(dir(d.id),"project.json")); val out=f.startWrite();try{out.write(encode(d).toString().toByteArray());f.finishWrite(out)}catch(t:Throwable){f.failWrite(out);throw t} }
    fun list():List<Document> = root.listFiles()?.filter{it.isDirectory}?.sortedByDescending{File(it,"project.json").lastModified()}?.mapNotNull{runCatching{decodeDoc(JSONObject(File(it,"project.json").readText()))}.getOrNull()}?:emptyList()
    fun bundle(d:Document,out:java.io.OutputStream){ZipOutputStream(out).use{z->z.putNextEntry(ZipEntry("project.json"));z.write(encode(d).toString().toByteArray());z.closeEntry();d.layers.flatMap{listOf(it.asset,it.maskAsset)}.filter{it.isNotEmpty()}.distinct().forEach{n->z.putNextEntry(ZipEntry("assets/${safe(n)}"));asset(d.id,n).inputStream().use{it.copyTo(z)};z.closeEntry()};d.layers.map{it.lut}.filter{it.startsWith("file:")}.distinct().forEach{n->val file=n.removePrefix("file:");z.putNextEntry(ZipEntry("assets/${safe(file)}"));asset(d.id,file).inputStream().use{it.copyTo(z)};z.closeEntry()}}}
    fun loadBundle(input:InputStream):Document {
        val id=newId();var json:JSONObject?=null;var bytes=0L;var entries=0
        try{java.util.zip.ZipInputStream(input).use{z->while(true){val e=z.nextEntry?:break;require(++entries<=300);if(e.name=="project.json"){val b=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=z.read(buf);if(n<0)break;require(b.size()+n<=8*1024*1024);b.write(buf,0,n)};json=JSONObject(b.toString("UTF-8"))}else if(e.name.startsWith("assets/")&&!e.isDirectory){val f=asset(id,e.name.removePrefix("assets/"));f.outputStream().use{out->val buf=ByteArray(65536);while(true){val n=z.read(buf);if(n<0)break;bytes+=n;require(bytes<=512L*1024*1024);out.write(buf,0,n)}}};z.closeEntry()}}
            val d=decodeDoc(json?:error("Missing project.json")).copy(id=id);d.layers.flatMap{listOf(it.asset,it.maskAsset)}.filter{it.isNotEmpty()}.forEach{require(asset(id,it).isFile)};save(d);return d
        }catch(t:Throwable){dir(id).deleteRecursively();throw t}
    }
    private fun arr(a:JSONArray)=List(a.length()){a.getJSONObject(it)}
    private fun point(p:Point)=JSONArray(listOf(p.x,p.y))
    private fun readPoint(a:JSONArray)=Point(a.getDouble(0).toFloat(),a.getDouble(1).toFloat())
    private fun encode(d:Document)=JSONObject().apply{put("schema",2);put("id",d.id);put("name",d.name);put("width",d.width);put("height",d.height);put("background",d.background);put("favorite",d.favorite);put("selected",d.selected);put("layers",JSONArray(d.layers.map{l->JSONObject().apply{
        put("id",l.id);put("name",l.name);put("asset",l.asset);put("sw",l.sourceWidth);put("sh",l.sourceHeight);put("text",l.text);put("textColor",l.textColor);put("font",l.font);put("x",l.x);put("y",l.y);put("w",l.width);put("h",l.height);put("angle",l.angle);put("flipX",l.flipX);put("flipY",l.flipY);put("visible",l.visible);put("locked",l.locked);put("opacity",l.opacity);put("blend",l.blend.name);put("adj",JSONObject(l.adjustments));put("crop",JSONArray(l.crop));put("lut",l.lut);put("lutStrength",l.lutStrength);put("filter",l.filter);put("filterStrength",l.filterStrength);put("textTemplate",l.textTemplate);put("maskAsset",l.maskAsset);put("raster",JSONArray(l.raster.map{st->JSONObject().apply{put("mode",st.mode.name);put("radius",st.radius);put("color",st.color);put("strength",st.strength);put("points",JSONArray(st.points.map{point(it)}));st.source?.let{put("source",point(it))}}}))
        put("surface",JSONObject().apply{val s=l.surface;put("material",s.material.name);put("ink",s.ink.name);put("displacement",s.displacement);put("texture",s.texture);put("light",s.light);put("edge",s.edge);put("mesh",JSONArray(s.mesh.map{point(it)}))})
        put("strokes",JSONArray(l.strokes.map{s->JSONObject().apply{put("radius",s.radius);put("mode",s.mode.name);put("feather",s.feather);put("points",JSONArray(s.points.map{point(it)}))}}))
    }}))}
    private fun JSONObject.f(k:String,default:Float=0f)=optDouble(k,default.toDouble()).toFloat().also{require(it.isFinite())}
    private fun decodeDoc(j:JSONObject):Document {
        require(j.getInt("schema")==2);val w=j.getInt("width");val h=j.getInt("height");require(w in 1..24000&&h in 1..24000)
        val ls=arr(j.getJSONArray("layers")).map{l->val s=l.getJSONObject("surface");val m=s.getJSONArray("mesh");val a=l.getJSONObject("adj");val c=l.getJSONArray("crop");val mesh=List(m.length()){readPoint(m.getJSONArray(it))};require(mesh.size==9&&c.length()==4)
            Layer(id=l.getString("id"),name=l.getString("name"),asset=l.getString("asset"),sourceWidth=l.getInt("sw").also{require(it>0)},sourceHeight=l.getInt("sh").also{require(it>0)},text=if(l.isNull("text"))null else l.optString("text"),textColor=l.optInt("textColor",-1),font=l.optString("font"),x=l.f("x"),y=l.f("y"),width=l.f("w").coerceAtLeast(.001f),height=l.f("h").coerceAtLeast(.001f),angle=l.f("angle"),flipX=l.optBoolean("flipX"),flipY=l.optBoolean("flipY"),visible=l.optBoolean("visible",true),locked=l.optBoolean("locked"),opacity=l.f("opacity",1f).coerceIn(0f,1f),blend=Blend.valueOf(l.getString("blend")),adjustments=a.keys().asSequence().associateWith{a.f(it).coerceIn(-1f,1f)},crop=List(4){c.getDouble(it).toFloat()},lut=l.optString("lut"),lutStrength=l.f("lutStrength",1f),surface=Surface(Material.valueOf(s.getString("material")),Ink.valueOf(s.getString("ink")),s.f("displacement"),s.f("texture"),s.f("light"),s.f("edge"),mesh),strokes=arr(l.getJSONArray("strokes")).map{st->val p=st.getJSONArray("points");Stroke(List(p.length()){readPoint(p.getJSONArray(it))},st.f("radius"),MaskMode.valueOf(st.getString("mode")),st.f("feather"))},filter=l.optString("filter","none"),filterStrength=l.f("filterStrength",1f).coerceIn(0f,1f),textTemplate=l.optString("textTemplate","none"),maskAsset=l.optString("maskAsset"),raster=arr(l.optJSONArray("raster")?:JSONArray()).map{st->val p=st.getJSONArray("points");RasterStroke(List(p.length()){readPoint(p.getJSONArray(it))},st.f("radius"),RasterMode.valueOf(st.getString("mode")),st.getInt("color"),st.f("strength"),st.optJSONArray("source")?.let{readPoint(it)})})
        };require(ls.size<=100);require(ls.map{it.id}.distinct().size==ls.size)
        return Document(j.getString("id"),j.getString("name"),w,h,ls,if(j.isNull("selected"))null else j.optString("selected"),j.optInt("background"),j.optBoolean("favorite"))
    }
}
