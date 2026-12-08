package id.nalaro.pics
import kotlin.math.*

// Port of the old editor's bounded proxy Lab edge-barrier flood segmentation.
// Pure Kotlin, used off the UI thread. Output is an alpha mask, never source pixels.
object Segmentation {
    fun mask(pixels:IntArray,w:Int,h:Int,mode:String,tolerance:Float=.38f,feather:Int=3,tap:Point?=null):IntArray {
        require(w>0&&h>0&&pixels.size==w*h&&w*h<=1_000_000);val n=w*h
        val L=FloatArray(n);val A=FloatArray(n);val B=FloatArray(n);val edges=FloatArray(n)
        fun linear(v:Int):Double {val x=v/255.0;return if(x>.04045)((x+.055)/1.055).pow(2.4) else x/12.92}
        fun f(v:Double)=if(v>.008856)Math.cbrt(v) else 7.787*v+16.0/116
        for(i in 0 until n){val p=pixels[i];val r=linear(p ushr 16 and 255);val g=linear(p ushr 8 and 255);val b=linear(p and 255);val x=f((r*.4124+g*.3576+b*.1805)/.95047);val y=f(r*.2126+g*.7152+b*.0722);val z=f((r*.0193+g*.1192+b*.9505)/1.08883);L[i]=(116*y-16).toFloat();A[i]=(500*(x-y)).toFloat();B[i]=(200*(y-z)).toFloat()}
        fun dist(l:Float,a:Float,b:Float)=sqrt(l*l+a*a+b*b)
        for(y in 1 until h-1)for(x in 1 until w-1){val i=y*w+x;val gx=L[i+1]-L[i-1];val gy=L[i+w]-L[i-w];edges[i]=sqrt(gx*gx+gy*gy+.65f*((A[i+1]-A[i-1]).pow(2)+(B[i+w]-B[i-w]).pow(2)))}
        val t=tolerance.coerceIn(0f,1f);val seed=12+48*t;val step=4.5f+18*t;val barrier=46-28*t;var alpha=FloatArray(n){1f}
        if(mode=="logo"){val corners=listOf(0,w-1,(h-1)*w,n-1);val cl=corners.map{L[it]}.average().toFloat();val ca=corners.map{A[it]}.average().toFloat();val cb=corners.map{B[it]}.average().toFloat();for(i in 0 until n)alpha[i]=((dist((L[i]-cl)*.85f,A[i]-ca,B[i]-cb)-seed*.45f)/(seed*.90f)).coerceIn(0f,1f)}else{
            val visited=BooleanArray(n);val queue=IntArray(n);val rl=FloatArray(n);val ra=FloatArray(n);val rb=FloatArray(n);var head=0;var tail=0
            fun push(i:Int){if(i !in 0 until n||visited[i])return;visited[i]=true;alpha[i]=0f;rl[i]=L[i];ra[i]=A[i];rb[i]=B[i];queue[tail++]=i}
            if(mode=="tap"){val p=tap?:error("Select a background point");push((p.y*(h-1)).roundToInt().coerceIn(0,h-1)*w+(p.x*(w-1)).roundToInt().coerceIn(0,w-1))}else{for(x in 0 until w)push(x);for(y in 0 until (h*(if(mode=="sky").18f else .82f)).roundToInt()){push(y*w);push(y*w+w-1)}}
            while(head<tail){val i=queue[head++];for(j in intArrayOf(i-1,i+1,i-w,i+w)){if(j !in 0 until n||visited[j]||abs(j%w-i%w)>1||edges[j]>barrier)continue;if(dist((L[j]-L[i])*.75f,A[j]-A[i],B[j]-B[i])<=step&&dist((L[j]-rl[i])*.55f,A[j]-ra[i],B[j]-rb[i])<=seed){push(j);rl[j]=rl[i]*.82f+L[j]*.18f;ra[j]=ra[i]*.82f+A[j]*.18f;rb[j]=rb[i]*.82f+B[j]*.18f}}}
        }
        repeat(feather.coerceIn(0,5)){val a=FloatArray(n);for(y in 0 until h)for(x in 0 until w){var sum=0f;var weight=0f;for(dy in -1..1)for(dx in -1..1){val xx=x+dx;val yy=y+dy;if(xx in 0 until w&&yy in 0 until h){val z=if(dx==0&&dy==0)4f else 1f;sum+=alpha[yy*w+xx]*z;weight+=z}};a[y*w+x]=sum/weight};alpha=a}
        return IntArray(n){(((alpha[it]-.12f)/.82f).coerceIn(0f,1f)*255).roundToInt().shl(24) or 0xffffff}
    }
}
