package id.nalaro.pics

import android.graphics.*
import kotlin.math.*

// Raster operations are immutable commands. Replayed at preview/export resolution;
// original source asset stays unchanged. Healing is local patch blending, not AI.
object RasterTools {
    fun apply(raw:Bitmap, strokes:List<RasterStroke>):Bitmap {
        val b=raw.copy(Bitmap.Config.ARGB_8888,true)?:error("Cannot allocate raster layer");raw.recycle()
        try {val c=Canvas(b); val w=b.width;val h=b.height
            for(st in strokes){if(st.points.isEmpty())continue;val r=(st.radius*min(w,h)).coerceAtLeast(1f);val strength=st.strength.coerceIn(0f,1f)
                val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=st.color;alpha=(strength*255).roundToInt();strokeWidth=2*r;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;style=Paint.Style.STROKE}
                if(st.mode in listOf(RasterMode.PAINT,RasterMode.MARKER,RasterMode.ERASE,RasterMode.DODGE,RasterMode.BURN)){
                    when(st.mode){RasterMode.MARKER->paint.alpha=(paint.alpha*.35).roundToInt();RasterMode.ERASE->paint.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_OUT);RasterMode.DODGE->{paint.color=Color.WHITE;paint.alpha=(strength*90).roundToInt();paint.xfermode=PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)};RasterMode.BURN->{paint.color=Color.BLACK;paint.alpha=(strength*90).roundToInt();paint.xfermode=PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)};else->Unit}
                    if(st.points.size==1){paint.style=Paint.Style.FILL;c.drawCircle(st.points[0].x*w,st.points[0].y*h,r,paint)}else{val path=Path().apply{moveTo(st.points.first().x*w,st.points.first().y*h);st.points.drop(1).forEach{lineTo(it.x*w,it.y*h)}};c.drawPath(path,paint)}
                }else{
                    val source=b.copy(Bitmap.Config.ARGB_8888,false)?:error("Patch allocation failed")
                    try{val first=st.points.first();val anchor=st.source?:Point((first.x+3*r/w).coerceIn(0f,1f),first.y);val size=(2*r).roundToInt().coerceAtLeast(2).coerceAtMost(max(w,h)*2);val patch=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
                        try{val pc=Canvas(patch);val dst=RectF(0f,0f,size.toFloat(),size.toFloat());val maskPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{shader=RadialGradient(size/2f,size/2f,size/2f,intArrayOf(Color.WHITE,Color.WHITE,Color.TRANSPARENT),floatArrayOf(0f,if(st.mode==RasterMode.CLONE).78f else .35f,1f),Shader.TileMode.CLAMP);xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)};val drawPaint=Paint(Paint.FILTER_BITMAP_FLAG).apply{alpha=(strength*255).roundToInt()}
                            fun dab(p:Point){val x=p.x*w;val y=p.y*h;val sx=(anchor.x+p.x-first.x)*w;val sy=(anchor.y+p.y-first.y)*h;val ix=sx.coerceIn(0f,w-1f);val iy=sy.coerceIn(0f,h-1f);patch.eraseColor(Color.TRANSPARENT);val srcRect=Rect((ix-r).toInt().coerceIn(0,w-1),(iy-r).toInt().coerceIn(0,h-1),(ix+r).roundToInt().coerceIn(1,w),(iy+r).roundToInt().coerceIn(1,h));if(srcRect.width()<=0||srcRect.height()<=0)return;pc.drawBitmap(source,srcRect,dst,Paint(Paint.FILTER_BITMAP_FLAG));pc.drawRect(dst,maskPaint);c.drawBitmap(patch,null,RectF(x-r,y-r,x+r,y+r),drawPaint)}
                            dab(first);for(i in 1 until st.points.size){val p=st.points[i-1];val q=st.points[i];val steps=ceil(hypot((q.x-p.x)*w,(q.y-p.y)*h)/max(1f,r*.45f)).toInt().coerceIn(1,256);for(j in 1..steps){val t=j.toFloat()/steps;dab(Point(p.x+(q.x-p.x)*t,p.y+(q.y-p.y)*t))}}
                        }finally{patch.recycle()}
                    }finally{source.recycle()}
                }
            };return b
        }catch(t:Throwable){b.recycle();throw t}
    }
}
object TextDecor {
    fun draw(c:Canvas,style:String,w:Int,h:Int,color:Int){if(style=="none")return;val p=Paint(Paint.ANTI_ALIAS_FLAG);val rect=RectF(w*.025f,h*.1f,w*.975f,h*.9f);val contrast=if(Color.red(color)+Color.green(color)+Color.blue(color)>384)0xff141820.toInt() else Color.WHITE
        p.color=contrast
        when(style){"glass_pill"->{p.alpha=145;c.drawRoundRect(rect,h*.35f,h*.35f,p)};"highlight"->{p.color=0xffe9b849.toInt();p.alpha=180;c.drawRect(rect.left,h*.45f,rect.right,h*.8f,p)};"editorial"->{p.strokeWidth=h*.025f;p.color=color;c.drawLine(rect.left,h*.12f,rect.right,h*.12f,p);c.drawLine(rect.left,h*.88f,rect.right,h*.88f,p)};"chat_modern","speech_pop"->{c.drawRoundRect(rect,h*.12f,h*.12f,p);val path=Path().apply{moveTo(w*.2f,h*.8f);lineTo(w*.15f,h*.99f);lineTo(w*.4f,h*.82f);close()};c.drawPath(path,p)};"cyber_tag","stamp"->{p.style=Paint.Style.STROKE;p.strokeWidth=h*.03f;p.color=if(style=="cyber_tag")0xff82bff4.toInt() else color;c.drawRoundRect(rect,h*.05f,h*.05f,p)};"ribbon"->{val path=Path().apply{moveTo(0f,h*.15f);lineTo(w.toFloat(),h*.15f);lineTo(w*.94f,h*.5f);lineTo(w.toFloat(),h*.85f);lineTo(0f,h*.85f);lineTo(w*.06f,h*.5f);close()};c.drawPath(path,p)}}
    }
}
