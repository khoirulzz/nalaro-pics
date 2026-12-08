package id.nalaro.pics
import java.io.File
import kotlin.math.abs
fun main(args:Array<String>){
    var n=0
    fun test(name:String,body:()->Unit){body();println("PASS $name");n++}
    val base=Document(width=4000,height=3000).let{d->d.add(fittedLayer("base","base.png",4000,3000,d,true))}
    test("100 slider updates produce one undo command") {val h=History(base);repeat(100){i->h.update{it.editLayer{l->l.copy(adjustments=mapOf("contrast" to i/100f))}}};h.commit();check(h.current.active()!!.adjustments["contrast"]==.99f);h.undo();check(h.current==base&&!h.canUndo);h.redo();check(h.current.active()!!.adjustments["contrast"]==.99f)}
    test("cancel restores document and preserves redo") {val h=History(base);h.edit{it.resize(1000,1000)};h.undo();h.update{it.resize(2000,2000)};h.cancel();check(h.current==base&&h.canRedo)}
    test("new edit invalidates redo") {val h=History(base);h.edit{it.resize(2000,2000)};h.undo();h.edit{it.resize(3000,3000)};check(!h.canRedo)}
    test("resize preserves layers and undo restores dimensions") {val h=History(base);h.edit{it.add(fittedLayer("Print","print.png",1000,1200,it))};val old=h.current;h.edit{it.resize(1000,2000)};check(h.current.layers.size==2);check(abs(h.current.layers[0].width*1000-old.layers[0].width*4000)<.001);h.undo();check(h.current==old)}
    test("duplicate stays non-destructive") {val h=History(base);h.edit{it.editLayer{l->l.copy(adjustments=mapOf("hue" to .3f),surface=Surface(Material.FABRIC))}};val l=h.current.active()!!;h.edit{it.duplicate()};val c=h.current.active()!!;check(c.id!=l.id&&c.asset==l.asset&&c.adjustments==l.adjustments&&c.surface==l.surface)}
    test("locked layer cannot be modified or deleted") {val h=History(base);h.edit{it.setLock()};val locked=h.current;h.edit{it.editLayer{l->l.copy(x=.1f)}};check(h.current==locked);h.edit{it.remove()};check(h.current==locked)}
    test("layer selection does not change image target") {val h=History(base);h.edit{it.add(Layer(text="test"))};h.edit{it.editLayer{l->l.copy(opacity=.4f)}};check(h.current.layers.first().opacity==1f);check(h.current.active()!!.opacity==.4f)}
    test("mask gesture is one transaction") {val h=History(base);val s=Stroke(listOf(Point(.1f,.1f)),.03f,MaskMode.ERASE);h.update{it.editLayer{l->l.copy(strokes=listOf(s))}};h.update{it.editLayer{l->l.copy(strokes=listOf(s.copy(points=s.points+Point(.2f,.2f))))}};h.commit();h.undo();check(h.current==base)}
    test("new project resets history and identity") {val h=History(base);h.edit{it.duplicate()};val d=Document();h.reset(d);check(h.current.id!=base.id&&!h.canUndo&&!h.canRedo)}
    test("history count budget enforced") {val h=History(base,maxCommands=3);repeat(10){i->h.edit{it.copy(name="step$i")}};repeat(3){h.undo()};check(!h.canUndo&&h.current.name=="step6")}
    test("history byte budget enforced") {val h=History(base,budgetBytes=1);h.edit{it.duplicate()};check(!h.canUndo&&h.current.layers.size==2)}
    test("layer coordinate conversion") {val l=base.active()!!;val p=layerPoint(l,base,Point(.25f,.75f));check(abs(p.x-.25f)<.001&&abs(p.y-.75f)<.001);check(abs(layerPoint(l.copy(flipX=true),base,Point(.25f,.75f)).x-.75f)<.001)}
    test("real bundled LUT parsing") {val files=File(args[0]).listFiles()!!.filter{it.extension=="cube"};check(files.size==4);for(f in files){val c=f.bufferedReader().use{Cube.parse(it.lineSequence())};check(c.rgb.size==c.size*c.size*c.size*3)}}
    test("invalid LUT rejected") {check(runCatching{Cube.parse(sequenceOf("LUT_3D_SIZE 2","0 0 0"))}.isFailure)}
    test("all legacy filter ids and text template ids present") {check(photoFilters.size==26&&photoFilters.map{it.id}.distinct().size==26&&textTemplates.size==9)}
    test("history timeline and jump round trip") {val h=History(base);repeat(5){i->h.edit{it.copy(name="step$i")}};val last=h.current;check(h.timeline().size==6);h.jump(2);check(h.current.name=="step1"&&h.canRedo);h.jump(5);check(h.current==last)}
    test("raster and automatic mask changes undo without modifying original asset") {val h=History(base);val original=base.active()!!.asset;h.edit{it.editLayer{l->l.copy(maskAsset="mask.png",raster=listOf(RasterStroke(listOf(Point(.5f,.5f)),.03f,RasterMode.PAINT,-1,1f)))}};check(h.current.active()!!.asset==original);h.undo();check(h.current==base);h.redo();check(h.current.active()!!.maskAsset=="mask.png")}
    test("tap segmentation removes connected background but retains contrasting subject") {val w=32;val h=32;val px=IntArray(w*h){i->if(i%w in 10..21&&i/w in 10..21)0xff101010.toInt() else -1};val m=Segmentation.mask(px,w,h,"tap",.38f,0,Point(0f,0f));check(m[0] ushr 24==0);check(m[16*w+16] ushr 24==255)}
    test("logo segmentation retains contrasting center") {val w=32;val px=IntArray(w*w){i->if(i%w in 10..21&&i/w in 10..21)0xff101010.toInt() else -1};val m=Segmentation.mask(px,w,w,"logo",.38f,0);check(m[0] ushr 24==0&&m[16*w+16] ushr 24==255)}
    println("$n tests passed")
}
