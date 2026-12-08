package id.nalaro.pics

import java.util.UUID
import kotlin.math.*

fun newId(): String = UUID.randomUUID().toString()

enum class Blend { NORMAL, MULTIPLY, SCREEN, OVERLAY, SOFT_LIGHT, DARKEN, LIGHTEN, DIFFERENCE, ADD }
enum class Material { OFF, FABRIC, PAPER, WALL, GLASS, CUSTOM }
enum class Ink { SCREEN_PRINT, DTG, VINTAGE, EMBROIDERY }
enum class MaskMode { ERASE, RESTORE }
enum class RasterMode { PAINT, MARKER, ERASE, CLONE, HEAL, INPAINT, DODGE, BURN }
data class RasterStroke(val points: List<Point>,val radius: Float,val mode: RasterMode,val color: Int,val strength: Float,val source: Point?=null)
data class PhotoFilter(val id:String,val category:String,val name:String)
val photoFilters=listOf(PhotoFilter("none","Foto","Asli"),
PhotoFilter("lomo","Foto","Lomo"),
PhotoFilter("cross","Foto","Silang"),
PhotoFilter("hdr","Foto","HDR"),
PhotoFilter("vintage","Foto","Pudar"),
PhotoFilter("matte","Foto","Matte"),
PhotoFilter("warm_lut","Foto","Emas"),
PhotoFilter("teal_lut","Foto","Sinema"),
PhotoFilter("bw","Artistik","Hitam Putih"),
PhotoFilter("sepia","Artistik","Sepia"),
PhotoFilter("sketch","Artistik","Sketsa"),
PhotoFilter("comic","Artistik","Komik"),
PhotoFilter("popart","Artistik","Pop Art"),
PhotoFilter("neon","Artistik","Tepi Neon"),
PhotoFilter("xray","Artistik","Sinar-X"),
PhotoFilter("thermal","Artistik","Termal"),
PhotoFilter("duotone","Artistik","Duotone"),
PhotoFilter("posterize","Artistik","Poster"),
PhotoFilter("pixel","Distorsi","Piksel"),
PhotoFilter("mirror","Distorsi","Cermin"),
PhotoFilter("splash","Distorsi","Percikan"),
PhotoFilter("gblur","Blur","Gaussian"),
PhotoFilter("f_polaroid","Bingkai","Polaroid"),
PhotoFilter("f_film","Bingkai","Film"),
PhotoFilter("f_round","Bingkai","Sudut"),
PhotoFilter("f_line","Bingkai","Garis"))
val textTemplates=listOf("none","glass_pill","highlight","editorial","chat_modern","cyber_tag","ribbon","speech_pop","stamp")
data class Point(val x: Float, val y: Float)
data class Stroke(val points: List<Point>, val radius: Float, val mode: MaskMode, val feather: Float = .3f)
// All geometry is normalized in document coordinates. Mesh offsets are normalized to layer bounds.
data class Surface(val material: Material = Material.OFF, val ink: Ink = Ink.SCREEN_PRINT,
    val displacement: Float = .35f, val texture: Float = .7f, val light: Float = .85f,
    val edge: Float = .15f, val mesh: List<Point> = List(9) { Point(0f, 0f) })
data class Layer(val id: String = newId(), val name: String = "Image", val asset: String = "",
    val sourceWidth: Int = 1, val sourceHeight: Int = 1, val text: String? = null,
    val textColor: Int = -1, val font: String = "", val x: Float = .5f, val y: Float = .5f,
    val width: Float = 1f, val height: Float = 1f, val angle: Float = 0f,
    val flipX: Boolean = false, val flipY: Boolean = false, val visible: Boolean = true,
    val locked: Boolean = false, val opacity: Float = 1f, val blend: Blend = Blend.NORMAL,
    val adjustments: Map<String, Float> = emptyMap(), val surface: Surface = Surface(),
    val strokes: List<Stroke> = emptyList(), val crop: List<Float> = listOf(0f,0f,1f,1f),
    val lut: String = "", val lutStrength: Float = 1f,
    val filter: String = "none", val filterStrength: Float = 1f, val textTemplate: String = "none", val maskAsset: String = "", val raster: List<RasterStroke> = emptyList())
data class Document(val id: String = newId(), val name: String = "Untitled", val width: Int = 1080,
    val height: Int = 1080, val layers: List<Layer> = emptyList(), val selected: String? = null,
    val background: Int = 0, val favorite: Boolean = false) {
    fun active(): Layer? = layers.firstOrNull { it.id == selected }
    fun editLayer(id: String? = selected, change: (Layer) -> Layer): Document = copy(layers = layers.map {
        if (it.id == id && !it.locked) change(it) else it
    })
    fun add(layer: Layer): Document = copy(layers = layers + layer, selected = layer.id)
    fun remove(): Document { val l=active() ?: return this; if(l.locked)return this
        val rest=layers.filterNot{it.id==l.id}; return copy(layers=rest, selected=rest.lastOrNull()?.id) }
    fun duplicate(): Document { val l=active()?:return this; return add(l.copy(id=newId(),name="${l.name} copy",locked=false)) }
    fun reorder(delta: Int): Document { val i=layers.indexOfFirst { it.id==selected }; val j=i+delta
        if(i !in layers.indices || j !in layers.indices)return this
        val list=layers.toMutableList(); val l=list.removeAt(i); list.add(j,l); return copy(layers=list.toList()) }
    fun resize(w: Int,h: Int): Document { require(w in 1..24000 && h in 1..24000); return copy(width=w,height=h,layers=layers.map{l->l.copy(x=.5f+(l.x-.5f)*width/w,y=.5f+(l.y-.5f)*height/h,width=l.width*width/w,height=l.height*height/h)}) }
    fun setLock(): Document = copy(layers=layers.map { if(it.id==selected)it.copy(locked=!it.locked) else it })
    fun setVisible(): Document = copy(layers=layers.map { if(it.id==selected)it.copy(visible=!it.visible) else it })
}

// Commands keep immutable document metadata only. Asset pixels are never copied into history.
// Transactions coalesce a continuous gesture; a new edit invalidates redo.
class History(initial: Document, private val maxCommands: Int = 200, private val budgetBytes: Long = 16L*1024*1024) {
    private data class Command(val before: Document,val after: Document,val bytes: Long)
    private val past=ArrayDeque<Command>(); private val future=ArrayDeque<Command>()
    var current=initial; private set
    private var start: Document?=null
    private var used=0L
    val canUndo get()=past.isNotEmpty() || (start!=null && start!=current)
    val canRedo get()=future.isNotEmpty() && start==null
    val inTransaction get()=start!=null
    fun begin(){ if(start==null)start=current }
    fun update(change:(Document)->Document){ begin(); current=change(current) }
    fun commit(){ val before=start?:return; start=null; if(before==current)return
        future.clear(); val cost=estimate(before)+estimate(current); past.add(Command(before,current,cost)); used+=cost
        while(past.size>maxCommands || used>budgetBytes){ val old=past.removeFirstOrNull()?:break; used-=old.bytes }
    }
    fun cancel(){ start?.let{current=it}; start=null }
    fun edit(change:(Document)->Document){ commit(); begin(); update(change); commit() }
    fun select(id:String?){ commit(); current=current.copy(selected=id?.takeIf{candidate->current.layers.any{it.id==candidate}}) }
    fun undo(){ commit(); val c=past.removeLastOrNull()?:return; used-=c.bytes; future.add(c); current=c.before }
    fun redo(){ val c=future.removeLastOrNull()?:return; past.add(c); used+=c.bytes; current=c.after }
    fun timeline(): List<Document> = if(past.isEmpty()) listOf(current)+future.reversed().map{it.after} else listOf(past.first().before)+past.map{it.after}.dropLast(1)+listOf(current)+future.reversed().map{it.after}
    val historyPosition get()=past.size
    fun jump(position:Int){commit();val target=position.coerceIn(0,past.size+future.size);while(past.size>target)undo();while(past.size<target)redo()}
    fun reset(doc:Document){ start=null; past.clear(); future.clear(); used=0; current=doc }
    private fun estimate(d:Document):Long=512L+d.layers.sumOf{ l->1024L+l.name.length*2L+(l.text?.length?:0)*2L+l.adjustments.size*64L+l.strokes.sumOf{64L+it.points.size*16L}+l.raster.sumOf{96L+it.points.size*16L} }
}

data class Control(val key:String,val label:String,val min:Float=-1f,val max:Float=1f)
val groups=linkedMapOf(
    "Light" to listOf(Control("exposure","Exposure"),Control("brightness","Brightness"),Control("contrast","Contrast"),Control("highlights","Highlights"),Control("shadows","Shadows"),Control("whites","Whites"),Control("blacks","Blacks")),
    "Color" to listOf(Control("warmth","Warmth"),Control("tint","Tint"),Control("saturation","Saturation"),Control("vibrance","Vibrance"),Control("hue","Hue")),
    "Detail" to listOf(Control("sharpness","Sharpen",0f),Control("clarity","Clarity"),Control("dehaze","Dehaze"),Control("blur","Blur",0f)),
    "Effects" to listOf(Control("fade","Fade",0f),Control("grain","Grain",0f),Control("vignette","Vignette"),Control("threshold","Threshold",0f),Control("halftone","Halftone",0f),Control("alphaBlack","Black to alpha",0f),Control("alphaWhite","White to alpha",0f),Control("duotone","Duotone amount",0f),Control("duoDark","Duotone shadow hue",0f),Control("duoLight","Duotone highlight hue",0f)),
    "Tone" to listOf("RGB","Red","Green","Blue").flatMapIndexed { i,n->listOf("Shadows","Midtones","Highlights").mapIndexed { j,range->Control("curve${i}_$j","$n $range") } },
    "HSL" to listOf("Red","Orange","Yellow","Green","Cyan","Blue","Purple","Magenta").flatMapIndexed { i,n->listOf(Control("hsl${i}h","$n hue"),Control("hsl${i}s","$n saturation"),Control("hsl${i}l","$n lightness")) },
    "Grade" to listOf("Shadow","Midtone","Highlight").flatMapIndexed { i,n->listOf(Control("grade${i}h","$n hue",0f),Control("grade${i}s","$n amount",0f)) }
)
fun fittedLayer(name:String,asset:String,w:Int,h:Int,doc:Document,base:Boolean=false):Layer {
    require(w>0&&h>0); val a=w.toFloat()/h; val da=doc.width.toFloat()/doc.height
    val scale=if(base)1f else .65f
    return Layer(name=name,asset=asset,sourceWidth=w,sourceHeight=h,width=min(1f,a/da)*scale,height=min(1f,da/a)*scale)
}
fun layerPoint(layer:Layer, doc:Document, point:Point):Point {
    val dx=(point.x-layer.x)*doc.width; val dy=(point.y-layer.y)*doc.height
    val angle=-layer.angle*PI/180; val x=(dx*cos(angle)-dy*sin(angle)).toFloat()/(layer.width*doc.width)+.5f
    val y=(dx*sin(angle)+dy*cos(angle)).toFloat()/(layer.height*doc.height)+.5f
    return Point(if(layer.flipX)1-x else x,if(layer.flipY)1-y else y)
}
