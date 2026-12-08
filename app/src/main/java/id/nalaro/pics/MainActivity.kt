package id.nalaro.pics

import android.content.Intent
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Build
import android.os.Environment
import java.io.File
import androidx.activity.result.PickVisualMediaRequest
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Toast
import android.widget.FrameLayout
import android.view.View
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.*

class MainActivity:ComponentActivity(){
    private lateinit var store:ProjectStore
    private lateinit var renderer:GpuRenderer
    private var gl:GLSurfaceView?=null
    private var overlay:SelectionOverlay?=null
    private var showTools by mutableStateOf(false)
    private var focusCanvas by mutableStateOf(false)
    private var paintArmed by mutableStateOf(false)
    private var lastSelectionTap=0L
    private var lastSelectionPoint=Point(-10000f,-10000f)
    private var drag:CanvasDrag?=null
    private var pinchLayer=false
    private var pinchAngle=0f
    private data class HitKey(val project:String,val asset:String,val text:String?,val font:String,val template:String,val color:Int,val mask:String)
    private data class HitMap(val width:Int,val height:Int,val alpha:ByteArray){
        fun at(p:Point):Int = alpha[(p.y*height).toInt().coerceIn(0,height-1)*width+(p.x*width).toInt().coerceIn(0,width-1)].toInt() and 255
    }
    private data class HitData(val image:HitMap,val mask:HitMap?)
    private val hitCache=LinkedHashMap<HitKey,HitData>()
    private fun hitKey(d:Document,l:Layer)=HitKey(d.id,l.asset,l.text,l.font,l.textTemplate,l.textColor,l.maskAsset)
    private fun alphaMap(b:Bitmap):HitMap{try{val w=b.width;val h=b.height;val px=IntArray(w*h);b.getPixels(px,0,w,0,0,w,h);return HitMap(w,h,ByteArray(px.size){i->(px[i] ushr 24).toByte()})}finally{b.recycle()}}
    private data class CanvasDrag(val layer:Layer,val start:Point,val mode:String,val handle:Int=-1)
    private var history=History(Document());private var doc by mutableStateOf(history.current)
    private var home by mutableStateOf(true);private var projects by mutableStateOf(emptyList<Document>())
    private var busy by mutableStateOf(false);private var message by mutableStateOf("");private var saved by mutableStateOf(true)
    private var undo by mutableStateOf(false);private var redo by mutableStateOf(false)
    private var tool by mutableStateOf("Transform");private var group by mutableStateOf("Light")
    private var brushMode by mutableStateOf(MaskMode.ERASE);private var brushSize by mutableFloatStateOf(.03f)
    private var brushFeather by mutableFloatStateOf(.3f);private var compare by mutableStateOf(false)
    private var snapshots by mutableStateOf(emptyList<Pair<String,Document>>());private var pickColorTarget by mutableStateOf("");private var sampledColor by mutableStateOf<Int?>(null)
    private var rasterMode by mutableStateOf(RasterMode.PAINT);private var rasterColor by mutableIntStateOf(-1);private var rasterStrength by mutableFloatStateOf(1f);private var rasterSource:Point?=null;private var sourcePicking by mutableStateOf(false);private var tapCutout by mutableStateOf(false);private var tolerance by mutableFloatStateOf(.38f);private var rasterStroke:RasterStroke?=null
    private var openAsBase=true
    private var pendingExport:File?=null
    private var pendingExportName=""
    private var pendingExportMime=""
    private var pendingExportSize=""
    private var exportStage by mutableStateOf("")
    private val saves=Channel<Document>(Channel.UNLIMITED)
    private val pick=registerForActivityResult(ActivityResultContracts.PickVisualMedia()){u->if(u!=null)importImage(u,openAsBase)}
    private val pickProject=registerForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null&&!busy){busy=true;lifecycleScope.launch{try{val d=withContext(Dispatchers.IO){contentResolver.openInputStream(u)?.use{store.loadBundle(it)}?:error("Cannot open project")};open(d)}catch(e:Exception){show(e.message?:"Import failed")}finally{busy=false}}}}
    private val pickLut=registerForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null&&!busy){val current=doc;val id=current.selected;busy=true;lifecycleScope.launch{try{val name=withContext(Dispatchers.IO){val n=newId()+".cube";val f=store.asset(current.id,n);try{contentResolver.openInputStream(u)?.use{input->f.outputStream().use{out->val buffer=ByteArray(8192);var total=0;while(true){val count=input.read(buffer);if(count<0)break;total+=count;require(total<=24*1024*1024);out.write(buffer,0,count)}}}?:error("Cannot read LUT");f.bufferedReader().use{Cube.parse(it.lineSequence())};n}catch(t:Throwable){f.delete();throw t}};if(doc.id==current.id){history.edit{it.editLayer(id){l->l.copy(lut="file:$name")}};publish();persist()}}catch(e:Exception){show(e.message?:"LUT import failed")}finally{busy=false}}}}
    private val createFile=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){r->
        val uri=r.data?.data
        if(r.resultCode==RESULT_OK&&uri!=null)writePreparedExport(uri)
        else discardExport()
    }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);window.statusBarColor=0xff101216.toInt();window.navigationBarColor=0xff101216.toInt();store=ProjectStore(this);renderer=GpuRenderer(this,store){m->runOnUiThread{show(m)}}
        lifecycleScope.launch{for(d in saves){try{withContext(Dispatchers.IO){store.save(d)};if(doc.id==d.id&&doc==d)saved=true}catch(e:Exception){show("Autosave failed: ${e.message}");saved=false}}}
        lifecycleScope.launch{projects=withContext(Dispatchers.IO){store.list()}}
        setContent{MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xffa0caff),background=Color(0xff101216),surface=Color(0xff171b21),surfaceVariant=Color(0xff252a33))){androidx.compose.material3.Surface(Modifier.fillMaxSize()){if(home)Home() else Editor()}}}
        handleIntent(intent)
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);handleIntent(intent)}
    @Suppress("DEPRECATION") private fun handleIntent(i:Intent?){val uri=when(i?.action){Intent.ACTION_SEND->i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM);Intent.ACTION_EDIT->i.data;else->null};if(uri!=null)importImage(uri,true)}
    override fun onResume(){super.onResume();gl?.onResume()}
    override fun onPause(){if(::store.isInitialized&&!home){commitGesture();persist()};gl?.onPause();super.onPause()}
    private fun show(s:String){message=s;Toast.makeText(this,s,Toast.LENGTH_LONG).show()}
    private fun redraw(){gl?.requestRender();overlay?.invalidate()}
    private fun toolsFor(l:Layer?):List<String> = when {
        l==null -> listOf("Text","Stickers","View")
        l.locked || !l.visible -> listOf("Transform","View")
        l.text!=null -> listOf("Transform","Text","Crop","Blend","View")
        else -> listOf("Transform","Crop","Adjust","Looks","Mask","Brush","Blend","Surface","View")
    }
    private fun publish(){doc=history.current;if(tool !in toolsFor(doc.active())){tool=if(doc.active()?.text!=null)"Text" else "Transform";if(doc.active()==null)tool="View"};renderer.document=doc;undo=history.canUndo;redo=history.canRedo;redraw()}
    private fun persist(){if(home)return;saved=false;saves.trySend(doc)}
    private fun exitCompare(){if(compare||renderer.compare){compare=false;renderer.compare=false}}
    private fun edit(f:(Document)->Document){if(busy)return;exitCompare();history.edit(f);publish();persist()}
    private fun update(f:(Document)->Document){if(busy)return;exitCompare();history.update(f);publish()}
    private fun commitGesture(){val active=history.inTransaction;history.commit();publish();if(active)persist()}
    private fun cancel(){history.cancel();publish()}
    private fun select(id:String){if(doc.selected==id)return;commitGesture();exitCompare();tapCutout=false;sourcePicking=false;pickColorTarget="";rasterSource=null;paintArmed=false;history.select(id);if(tool in listOf("Mask","Brush","Crop","Surface","View"))tool="Transform";publish();persist()}
    private fun chooseTool(n:String){commitGesture();exitCompare();drag=null;tapCutout=false;sourcePicking=false;pickColorTarget="";paintArmed=false;tool=n;showTools=n!="View";redraw()}
    private fun open(d:Document){history.reset(d);snapshots=emptyList();pickColorTarget="";sampledColor=null;home=false;tool="Transform";showTools=false;focusCanvas=false;paintArmed=false;group="Light";compare=false;drag=null;renderer.compare=false;renderer.zoom=1f;renderer.pan=Point(0f,0f);publish();persist()}
    private fun closeEditor(){if(busy)return;commitGesture();persist();updateThumb();home=true;hitCache.clear();gl=null;overlay=null;lifecycleScope.launch{delay(250);projects=withContext(Dispatchers.IO){store.list()}}}
    private fun importImage(uri:Uri,base:Boolean){if(busy)return;commitGesture();val start=if(base)Document(name="Untitled")else doc;busy=true;lifecycleScope.launch{try{val l=withContext(Dispatchers.IO){store.importImage(start,uri,base)};if(base){open(start.copy(name=l.name.substringBeforeLast('.').ifBlank{"Photo"},width=l.sourceWidth,height=l.sourceHeight).add(l))}else if(doc.id==start.id){history.edit{it.add(l)};publish();persist();chooseTool("Transform")}}catch(e:Throwable){show("Import: ${e.message}")}finally{busy=false}}}
    private fun bundled(path:String,base:Boolean){if(busy)return;commitGesture();val start=if(base)Document()else doc;busy=true;lifecycleScope.launch{try{val l=withContext(Dispatchers.IO){store.importBundled(start,path,base)};if(base)open(start.copy(name=l.name,width=l.sourceWidth,height=l.sourceHeight).add(l))else if(doc.id==start.id){history.edit{it.add(l)};publish();persist();chooseTool("Transform")}}catch(t:Throwable){show("Import: ${t.message}")}finally{busy=false}}}
    private fun segment(mode:String,tap:Point?=null){if(busy)return;commitGesture();val d=doc;val l=d.active()?.takeIf{!it.locked&&it.text==null}?:return;val t=tolerance;busy=true;lifecycleScope.launch{try{val asset=withContext(Dispatchers.Default){val b=store.decode(d.id,l,768);try{val w=b.width;val h=b.height;val pixels=IntArray(w*h);b.getPixels(pixels,0,w,0,0,w,h);val m=Bitmap.createBitmap(Segmentation.mask(pixels,w,h,mode,t,3,tap),w,h,Bitmap.Config.ARGB_8888);try{withContext(Dispatchers.IO){store.saveBitmap(d.id,m)}}finally{m.recycle()}}finally{b.recycle()}};if(doc.id==d.id){history.edit{it.editLayer(l.id){a->a.copy(maskAsset=asset,strokes=emptyList())}};publish();persist()}}catch(t:Throwable){show("Cutout failed: ${t.message}")}finally{busy=false}}}
    private fun flatten(){if(busy||doc.layers.isEmpty())return;commitGesture();val d=doc;val view=gl?:return;busy=true;renderer.enqueueFrameTask{try{val b=renderer.export(d);runOnUiThread{lifecycleScope.launch{try{val asset=withContext(Dispatchers.IO){try{store.saveBitmap(d.id,b)}finally{b.recycle()}};if(doc.id==d.id){history.edit{it.copy(layers=emptyList(),selected=null).add(fittedLayer("Flattened",asset,d.width,d.height,d,true))};publish();persist()}}catch(t:Throwable){show("Flatten failed: ${t.message}")}finally{busy=false}}}}catch(t:Throwable){runOnUiThread{busy=false;show("Flatten failed: ${t.message}")}}finally{view.requestRender()}};view.requestRender()}
    private fun updateThumb(){val d=doc;val view=gl?:return;if(d.layers.isEmpty())return;view.queueEvent{runCatching{val b=renderer.thumbnail(d);try{store.saveThumbnail(d.id,b)}finally{b.recycle()}};view.requestRender()}}
    private fun chooseImage(base:Boolean){if(busy)return;openAsBase=base;pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}
    private fun discardExport(){
        pendingExport?.delete();pendingExport=null;pendingExportName="";pendingExportMime="";pendingExportSize="";exportStage="";busy=false
    }
    private fun askExport(format:String,quality:Int,gallery:Boolean){
        if(busy)return
        commitGesture()
        val d=doc;val project=format=="Project"
        val ext=when(format){"PNG"->"png";"JPEG"->"jpg";"WebP"->"webp";else->"pfproj"}
        val mime=when(format){"PNG"->"image/png";"JPEG"->"image/jpeg";"WebP"->"image/webp";else->"application/zip"}
        discardExport()
        pendingExportName=d.name.replace(Regex("[^a-zA-Z0-9 _-]"),"_").ifBlank{"Nalaro Pics"}+".$ext"
        pendingExportMime=mime;pendingExportSize=if(project)"Project" else "${d.width} × ${d.height}"
        busy=true;exportStage=if(project)"Preparing project" else "Rendering"
        if(project){
            lifecycleScope.launch{
                try{
                    pendingExport=withContext(Dispatchers.IO){
                        val file=File.createTempFile("nalaro-export-",".pfproj",cacheDir)
                        try{file.outputStream().use{store.bundle(d,it)};check(file.length()>0){"Empty project"};file}catch(t:Throwable){file.delete();throw t}
                    }
                    openExportDestination(false)
                }catch(t:Throwable){discardExport();show("Export failed: ${t.message}")}
            }
            return
        }
        val view=gl
        if(view==null){discardExport();show("Editor not ready");return}
        // Render while the editor is resumed and inside a frame with a current EGL context.
        renderer.enqueueFrameTask{
            try{
                val bitmap=renderer.export(d)
                runOnUiThread{
                    if(isFinishing||isDestroyed){bitmap.recycle();discardExport()}
                    else lifecycleScope.launch{
                        try{
                            exportStage="Encoding"
                            pendingExport=withContext(Dispatchers.IO){
                                val file=File.createTempFile("nalaro-export-",".${ext}",cacheDir)
                                try{
                                    val fmt=when(format){"JPEG"->Bitmap.CompressFormat.JPEG;"WebP"->if(Build.VERSION.SDK_INT>=30)Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP;else->Bitmap.CompressFormat.PNG}
                                    file.outputStream().use{out->check(bitmap.compress(fmt,quality,out)){"Image encoder failed"};out.flush()}
                                    check(file.length()>0){"Empty image"};file
                                }catch(t:Throwable){file.delete();throw t}finally{bitmap.recycle()}
                            }
                            openExportDestination(gallery)
                        }catch(t:Throwable){discardExport();show("Export failed: ${t.message}")}
                    }
                }
            }catch(t:Throwable){runOnUiThread{discardExport();show("Export failed: ${t.message}")}}
        }
        view.requestRender()
    }
    private fun openExportDestination(gallery:Boolean){
        if(gallery&&Build.VERSION.SDK_INT>=29){
            val file=pendingExport?:run{discardExport();show("Export file missing");return}
            val name=pendingExportName;val mime=pendingExportMime;val size=pendingExportSize
            exportStage="Saving to gallery"
            lifecycleScope.launch{
                try{
                    withContext(Dispatchers.IO){
                        val values=ContentValues().apply{
                            put(MediaStore.Images.Media.DISPLAY_NAME,name)
                            put(MediaStore.Images.Media.MIME_TYPE,mime)
                            put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/Nalaro Pics")
                            put(MediaStore.Images.Media.IS_PENDING,1)
                        }
                        val uri=contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)?:error("Cannot create gallery image")
                        try{
                            contentResolver.openOutputStream(uri,"w")?.use{out->file.inputStream().use{it.copyTo(out)};out.flush()}?:error("Cannot write gallery image")
                            val finished=ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)}
                            check(contentResolver.update(uri,finished,null,null)>0){"Cannot publish gallery image"}
                        }catch(t:Throwable){runCatching{contentResolver.delete(uri,null,null)};throw t}
                    }
                    show("Saved to gallery · $size")
                }catch(t:Throwable){show("Export failed: ${t.message}")}finally{discardExport()}
            }
        }else{
            exportStage="Choose destination"
            try{createFile.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type=pendingExportMime;putExtra(Intent.EXTRA_TITLE,pendingExportName);addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)})}
            catch(t:Throwable){discardExport();show("Cannot open save dialog: ${t.message}")}
        }
    }
    private fun writePreparedExport(uri:Uri){
        val file=pendingExport?:run{discardExport();show("Export file missing. Try again.");return}
        val size=pendingExportSize
        busy=true;exportStage="Saving"
        lifecycleScope.launch{
            try{
                withContext(Dispatchers.IO){contentResolver.openOutputStream(uri,"wt")?.use{out->file.inputStream().use{it.copyTo(out)};out.flush()}?:error("Cannot write file")}
                show("Saved · $size")
            }catch(t:Throwable){show("Save failed: ${t.message}")}finally{discardExport()}
        }
    }
    @Composable private fun Home(){var blank by remember{mutableStateOf(false)};var sample by remember{mutableStateOf(false)};Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Icon(Icons.Default.PhotoCamera,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp));Text("Nalaro Pics",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
        }
        HomeHero()
        Button({chooseImage(true)},Modifier.fillMaxWidth(),enabled=!busy){Icon(Icons.Default.AddPhotoAlternate,null);Spacer(Modifier.width(8.dp));Text("Open photo")}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton({blank=true},Modifier.weight(1f),enabled=!busy){Text("New canvas")};OutlinedButton({pickProject.launch(arrayOf("application/zip","application/octet-stream","*/*"))},Modifier.weight(1f),enabled=!busy){Text("Import project")}}
        OutlinedButton({sample=true},Modifier.fillMaxWidth(),enabled=!busy){Text("Sample gallery")};if(busy)LinearProgressIndicator(Modifier.fillMaxWidth());Text("Recent projects",style=MaterialTheme.typography.titleMedium);if(projects.isEmpty())Text("No projects yet",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        projects.sortedByDescending{it.favorite}.forEach{p->Card(Modifier.fillMaxWidth().clickable(enabled=!busy){open(p)}){Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){val thumb=produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,p.id,store.thumbnail(p.id).lastModified()){value=withContext(Dispatchers.IO){android.graphics.BitmapFactory.decodeFile(store.thumbnail(p.id).path)?.asImageBitmap()}};thumb.value?.let{Image(it,null,Modifier.size(56.dp))};Column(Modifier.weight(1f).padding(8.dp)){Text(p.name,fontWeight=FontWeight.Medium);Text("${p.width} × ${p.height} · ${p.layers.size} layers",color=Color.Gray)};IconButton({lifecycleScope.launch{try{withContext(Dispatchers.IO){store.save(p.copy(favorite=!p.favorite))};projects=withContext(Dispatchers.IO){store.list()}}catch(t:Throwable){show("Favorite failed: ${t.message}")}}}){Icon(if(p.favorite)Icons.Default.Star else Icons.Default.StarBorder,"Favorite")}}}}
    };if(sample)AssetDialog("samples",{sample=false}){path->sample=false;bundled(path,true)};if(blank)SizeDialog(1080,1080,{blank=false}){w,h->blank=false;open(Document(width=w,height=h))}}
    @Composable private fun HomeHero(){
        val photo=produceState<androidx.compose.ui.graphics.ImageBitmap?>(null){value=withContext(Dispatchers.IO){runCatching{assets.open("samples/danau_alpen.jpg").use{android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply{inSampleSize=2})}?.asImageBitmap()}.getOrNull()}}
        Box(Modifier.fillMaxWidth().height(216.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xff273440))){
            photo.value?.let{Image(it,"Landscape photo editing preview",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0x4410141a),Color(0xee10141a)))))
            Text("Photo editor",Modifier.align(Alignment.BottomStart).padding(16.dp),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,color=Color.White)
        }
    }
    @Composable private fun Editor(){var export by remember{mutableStateOf(false)};var resize by remember{mutableStateOf(false)};var textEdit by remember{mutableStateOf(false)};var rename by remember{mutableStateOf(false)};var showLayers by remember{mutableStateOf(false)};var timeline by remember{mutableStateOf(false)};var stickers by remember{mutableStateOf(false)};var colorDialog by remember{mutableStateOf(false)};var flattenConfirm by remember{mutableStateOf(false)};var metadata by remember{mutableStateOf(false)};var more by remember{mutableStateOf(false)};var addText by remember{mutableStateOf(false)};var renameLayer by remember{mutableStateOf(false)}
        val selectionKeys=doc.layers.map{hitKey(doc,it)}
        LaunchedEffect(doc.id,selectionKeys){
            val d=doc
            hitCache.keys.retainAll(selectionKeys.toSet())
            for(l in d.layers){val key=hitKey(d,l);if(key in hitCache)continue
                val data=withContext(Dispatchers.IO){runCatching{
                    val image=alphaMap(store.decode(d.id,l.copy(raster=emptyList()),128))
                    val mask=l.maskAsset.takeIf{it.isNotBlank()}?.let{asset->android.graphics.BitmapFactory.decodeFile(store.asset(d.id,asset).path)?.let{b->
                        val size=max(b.width,b.height);val small=if(size>128)Bitmap.createScaledBitmap(b,max(1,b.width*128/size),max(1,b.height*128/size),true)else b
                        if(small!==b)b.recycle();alphaMap(small)
                    }}
                    HitData(image,mask)
                }.getOrNull()}
                if(data!=null)hitCache[key]=data
            }
        }
        BackHandler{if(busy)return@BackHandler;if(focusCanvas)focusCanvas=false else if(showLayers)showLayers=false else if(showTools){showTools=false;paintArmed=false;tool="Transform";redraw()} else closeEditor()}
        Column(Modifier.fillMaxSize()){
            if(!focusCanvas)Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){IconButton({closeEditor()},enabled=!busy){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Home",Modifier.size(19.dp))};Column(Modifier.weight(1f).clickable{rename=true}){Text(doc.name,maxLines=1,fontWeight=FontWeight.Medium);Text(if(saved)"Saved" else "Saving…",style=MaterialTheme.typography.labelSmall,color=Color.Gray)};IconButton({commitGesture();exitCompare();history.undo();publish();persist()},enabled=undo&&!busy){Icon(Icons.AutoMirrored.Filled.Undo,"Undo",Modifier.size(19.dp))};IconButton({commitGesture();exitCompare();history.redo();publish();persist()},enabled=redo&&!busy){Icon(Icons.AutoMirrored.Filled.Redo,"Redo",Modifier.size(19.dp))};Button({export=true},enabled=!busy){Text("Export")}}
            if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());if(exportStage.isNotEmpty())Text(exportStage,Modifier.padding(horizontal=12.dp,vertical=2.dp),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
            if(pickColorTarget.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically){Text("Tap image to sample color",Modifier.weight(1f));TextButton({pickColorTarget=""}){Text("Cancel")}};sampledColor?.let{c->Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(28.dp).background(Color(c)));Text(String.format(" #%06X",c and 0xffffff));TextButton({sampledColor=null}){Text("Dismiss")}}}
            AndroidView(factory={ctx->FrameLayout(ctx).apply{
                val params=FrameLayout.LayoutParams(-1,-1)
                val surface=GLSurfaceView(ctx).apply{setEGLContextClientVersion(3);setEGLConfigChooser(8,8,8,8,0,0);preserveEGLContextOnPause=true;setRenderer(renderer);renderMode=GLSurfaceView.RENDERMODE_WHEN_DIRTY}
                gl=surface;addView(surface,params)
                val controls=SelectionOverlay();this@MainActivity.overlay=controls;addView(controls,FrameLayout.LayoutParams(-1,-1))
            }},modifier=Modifier.weight(1f).fillMaxWidth(),update={redraw()},onReset=null,onRelease={gl?.onPause();gl=null;overlay=null})
            Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton({renderer.zoom=1f;renderer.pan=Point(0f,0f);redraw()}){Icon(Icons.Default.FitScreen,"Fit canvas",Modifier.size(18.dp))}
                IconButton({compare=!compare;renderer.compare=compare;redraw()}){Icon(Icons.Default.Compare,"Compare",Modifier.size(18.dp),tint=if(compare)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)}
                Column(Modifier.weight(1f).clickable{if(!focusCanvas)showLayers=true}){
                    Text(if(compare)"Original" else doc.active()?.name?:"No layer selected",style=MaterialTheme.typography.labelMedium,maxLines=1)
                    Text("${doc.width} × ${doc.height}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
                }
                IconButton({focusCanvas=!focusCanvas;if(focusCanvas){showLayers=false;showTools=false;paintArmed=false;tool="Transform"};redraw()}){Icon(if(focusCanvas)Icons.Default.FullscreenExit else Icons.Default.Fullscreen,"Canvas workspace",Modifier.size(18.dp))}
                if(!focusCanvas){
                    IconButton({showTools=!showTools;if(showTools&&tool=="View")tool="Transform";if(!showTools)paintArmed=false;redraw()}){Icon(if(showTools)Icons.Default.ExpandMore else Icons.Default.ExpandLess,"Toggle tool panel",Modifier.size(18.dp))}
                    IconButton({showLayers=true}){Icon(Icons.Default.Layers,"Layers",Modifier.size(18.dp))}
                }
            }
            if(showTools&&!focusCanvas){val layer=doc.active();Column(Modifier.fillMaxWidth().heightIn(max=160.dp).verticalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=2.dp)){
                if(layer==null){Text("No layer selected",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                else if(layer.locked||!layer.visible){Text(if(layer.locked)"Layer locked" else "Layer hidden",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                else key(layer.id,tool){when(tool){"Adjust"->Adjustments(layer);"Transform"->Transform(layer);"Crop"->CropPanel(layer);"Blend"->BlendPanel(layer);"View"->Text("Pinch to zoom",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant);"Surface"->SurfacePanel(layer);"Mask"->MaskPanel(layer);"Brush"->BrushPanel();"Looks"->Looks(layer);"Text"->{if(layer.text!=null){Button({textEdit=true}){Text("Edit text")};Row(Modifier.horizontalScroll(rememberScrollState())){listOf("#FFFFFF","#000000","#E64949","#A0CAFF","#FFC857").forEach{c->Box(Modifier.padding(4.dp).size(40.dp).background(Color(AColor.parseColor(c))).clickable{edit{it.editLayer{l->l.copy(textColor=AColor.parseColor(c))}}})}};TextButton({colorDialog=true}){Text("Custom RGB / HEX")};TextButton({pickColorTarget="text";sampledColor=null}){Text("Pick from image")};ChipRow(textTemplates,layer.textTemplate){n->edit{it.editLayer{l->l.copy(textTemplate=n)}}};val fonts=remember{assets.list("fonts")?.filter{it.endsWith(".ttf")||it.endsWith(".otf")}.orEmpty()};ChipRow(fonts,layer.font){n->edit{it.editLayer{l->l.copy(font=n)}}}}else TextButton({textEdit=true}){Text("Add text")}}}
            }}}
            if(!focusCanvas){HorizontalDivider()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                CompactTool("Image",Icons.Default.AddPhotoAlternate,false,!busy){chooseImage(false)}
                val options=toolsFor(doc.active())
                val order=listOf("Transform","Adjust","Crop","Mask","Looks","Blend","Surface","Brush","Text","View")
                order.filter{it in options}.forEach{n->
                    val label=when(n){"Transform"->"Move";"Mask"->"Remove BG";"Brush"->"Retouch";"Surface"->"Smart Surface";else->n}
                    CompactTool(label,when(n){"Transform"->Icons.Default.OpenWith;"Crop"->Icons.Default.Crop;"Mask"->Icons.Default.ContentCut;"Adjust"->Icons.Default.Tune;"Looks"->Icons.Default.Filter;"Blend"->Icons.Default.Layers;"Surface"->Icons.Default.GridOn;"Brush"->Icons.Default.Brush;"Text"->Icons.Default.TextFields;else->Icons.Default.ZoomIn},tool==n,!busy){if(n==tool&&showTools){showTools=false;paintArmed=false;redraw()}else chooseTool(n);if(n=="Text"&&doc.active()?.text==null){addText=true;textEdit=true}}
                }
                CompactTool("Text",Icons.Default.TextFields,false,!busy){addText=true;textEdit=true}
                CompactTool("Sticker",Icons.Default.EmojiEmotions,false,!busy){stickers=true}
                Box{CompactTool("More",Icons.Default.MoreHoriz,false,!busy){more=true}
                    DropdownMenu(expanded=more,onDismissRequest={more=false}){
                        DropdownMenuItem(text={Text("History")},onClick={more=false;timeline=true})
                        DropdownMenuItem(text={Text("Canvas size")},onClick={more=false;resize=true})
                        DropdownMenuItem(text={Text("Flatten layers")},onClick={more=false;flattenConfirm=true})
                        DropdownMenuItem(text={Text("Project info")},onClick={more=false;metadata=true})
                    }
                }
            }
            }
        }
        if(showLayers)AlertDialog(onDismissRequest={showLayers=false},title={Text("Layers")},text={Column{
            LayerList()
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton({showLayers=false;renameLayer=true},enabled=doc.active()?.locked==false){Text("Rename")}
                TextButton({showLayers=false;chooseImage(false)},enabled=!busy){Text("Add image")}
            }
        }},confirmButton={TextButton({showLayers=false}){Text("Done")}})
        if(stickers)AssetDialog("stickers",{stickers=false}){path->stickers=false;bundled(path,false)}
        if(metadata){val a=doc.layers.firstOrNull{it.asset.isNotBlank()};val info=produceState("",a?.asset){value=withContext(Dispatchers.IO){if(a==null)"No original image" else runCatching{val ex=android.media.ExifInterface(store.asset(doc.id,a.asset).path);listOfNotNull(ex.getAttribute(android.media.ExifInterface.TAG_MAKE),ex.getAttribute(android.media.ExifInterface.TAG_MODEL),ex.getAttribute(android.media.ExifInterface.TAG_DATETIME)).joinToString(" · ").ifBlank{"No camera metadata"}}.getOrDefault("No camera metadata")}};AlertDialog(onDismissRequest={metadata=false},title={Text("Project information")},text={Text("${doc.name}\n${doc.width} × ${doc.height} · ${doc.layers.size} layers\n${info.value}\n\nImage export strips original EXIF metadata by re-encoding. Editable project export retains original assets.")},confirmButton={TextButton({metadata=false}){Text("Close")}})}
        if(timeline){val steps=history.timeline();AlertDialog(onDismissRequest={timeline=false},title={Text("History")},text={Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())){TextButton({commitGesture();snapshots=(snapshots+("Snapshot ${snapshots.size+1}" to doc)).takeLast(20)}){Text("Create snapshot")};snapshots.forEach{(name,state)->TextButton({edit{state};timeline=false}){Text("$name · ${state.layers.size} layers")}};steps.forEachIndexed{i,d->TextButton({history.jump(i);publish();persist();timeline=false}){Text("${if(i==history.historyPosition) "• " else ""}$i · ${d.name} · ${d.layers.size} layers · ${d.width}×${d.height}")}}}},confirmButton={TextButton({timeline=false}){Text("Close")}})}
        if(flattenConfirm)AlertDialog(onDismissRequest={flattenConfirm=false},title={Text("Flatten layers?")},text={Text("Create one composite layer. You can undo this action during this session.")},confirmButton={TextButton({flattenConfirm=false;flatten()}){Text("Flatten")}},dismissButton={TextButton({flattenConfirm=false}){Text("Cancel")}})
        if(colorDialog)ColorDialog(doc.active()?.textColor?:-1,{colorDialog=false}){v->colorDialog=false;edit{it.editLayer{l->l.copy(textColor=v)}}}
        if(export)ExportDialog({export=false}){f,q,gallery->export=false;askExport(f,q,gallery)}
        if(resize)SizeDialog(doc.width,doc.height,{resize=false}){w,h->resize=false;edit{it.resize(w,h)}}
        if(textEdit){val l=doc.active()?.takeIf{it.text!=null&&!addText};TextDialog("Text",l?.text?:"",{textEdit=false;addText=false}){v->textEdit=false;addText=false;if(v.isNotBlank()){edit{d->if(l!=null)d.editLayer(l.id){it.copy(text=v)} else d.add(Layer(name="Text",text=v,sourceWidth=1200,sourceHeight=400,width=.75f,height=(.75f*d.width/d.height/3f).coerceIn(.04f,1f),font="NotoSansDisplay-Bold.ttf"))};chooseTool("Text")}}}
        if(renameLayer){val active=doc.active();if(active!=null)TextDialog("Layer name",active.name,{renameLayer=false}){v->renameLayer=false;if(v.isNotBlank())edit{it.editLayer(active.id){a->a.copy(name=v.trim())}}}else renameLayer=false}
        if(rename)TextDialog("Project name",doc.name,{rename=false}){v->rename=false;if(v.isNotBlank())edit{it.copy(name=v)}}
    }
    @Composable private fun AssetDialog(folder:String,close:()->Unit,choose:(String)->Unit){val names=remember(folder){assets.list(folder)?.filter{it.endsWith(".jpg")||it.endsWith(".png")}.orEmpty()};AlertDialog(onDismissRequest=close,title={Text(if(folder=="samples")"Sample gallery" else "Stickers")},text={Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState())){names.forEach{n->Row(Modifier.fillMaxWidth().clickable{choose("$folder/$n")}.padding(8.dp),verticalAlignment=Alignment.CenterVertically){val thumb=produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,n){value=withContext(Dispatchers.IO){runCatching{assets.open("$folder/$n").use{android.graphics.BitmapFactory.decodeStream(it)}?.let{b->val size=max(b.width,b.height);val small=if(size>128)Bitmap.createScaledBitmap(b,max(1,b.width*128/size),max(1,b.height*128/size),true)else b;if(small!==b)b.recycle();small.asImageBitmap()}}.getOrNull()}};thumb.value?.let{Image(it,null,Modifier.size(56.dp))};Text(n.substringBeforeLast('.').replace('_',' '),Modifier.padding(8.dp))}}}},confirmButton={TextButton(close){Text("Close")}})}
    @Composable private fun ColorDialog(initial:Int,close:()->Unit,apply:(Int)->Unit){var hex by remember{mutableStateOf(String.format("#%06X",initial and 0xffffff))};val c=runCatching{AColor.parseColor(hex)}.getOrNull();AlertDialog(onDismissRequest=close,title={Text("Color")},text={Column{OutlinedTextField(hex,{hex=it},label={Text("HEX #RRGGBB")});if(c!=null){Box(Modifier.fillMaxWidth().height(36.dp).background(Color(c)));listOf("Red","Green","Blue").forEachIndexed{i,label->val channels=listOf(AColor.red(c),AColor.green(c),AColor.blue(c));Text("$label ${channels[i]}");CompactSlider(channels[i]/255f,0f,1f,true,{v->val rgb=channels.toMutableList();rgb[i]=(v*255).roundToInt();hex=String.format("#%02X%02X%02X",rgb[0],rgb[1],rgb[2])},modifier=Modifier.fillMaxWidth())}}}},confirmButton={TextButton({apply(c!!)},enabled=c!=null){Text("Apply")}},dismissButton={TextButton(close){Text("Cancel")}})}
    @Composable private fun BrushPanel(){var color by remember{mutableStateOf(false)};Row(verticalAlignment=Alignment.CenterVertically){TextButton({paintArmed=!paintArmed;redraw()}){Text(if(paintArmed)"Done retouching" else "Start retouch")};TextButton({paintArmed=false;chooseTool("Transform")}){Text("Select object")}};ChipRow(RasterMode.entries.map{it.name},rasterMode.name){rasterMode=RasterMode.valueOf(it);rasterSource=null;paintArmed=true};Param("Brush size",brushSize,.005f,.2f,.03f,{brushSize=it});Param("Strength",rasterStrength,0f,1f,1f,{rasterStrength=it});TextButton({color=true}){Text("Brush color")};TextButton({pickColorTarget="brush";sampledColor=null}){Text("Pick from image")};if(rasterMode in listOf(RasterMode.CLONE,RasterMode.HEAL,RasterMode.INPAINT)){TextButton({sourcePicking=true}){Text(if(sourcePicking)"Tap source on image" else "Choose source")};Text("Set a source point before retouching.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)};TextButton({edit{it.editLayer{l->l.copy(raster=emptyList())}}}){Text("Reset brush edits")};if(color)ColorDialog(rasterColor,{color=false}){rasterColor=it;color=false}}
    @Composable private fun CompactTool(label:String,icon:ImageVector,selected:Boolean,enabled:Boolean,onClick:()->Unit){
        val foreground=if(!enabled)MaterialTheme.colorScheme.onSurface.copy(alpha=.38f) else if(selected)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        Box(Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).clip(RoundedCornerShape(8.dp))
            .selectable(selected=selected,enabled=enabled,role=Role.Button,onClick=onClick).padding(horizontal=7.dp),contentAlignment=Alignment.Center){
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
                Box(Modifier.size(26.dp,23.dp).clip(RoundedCornerShape(6.dp)).background(if(selected)MaterialTheme.colorScheme.primary.copy(alpha=.14f) else Color.Transparent),contentAlignment=Alignment.Center){Icon(icon,null,Modifier.size(17.dp),tint=foreground)}
                Text(label,fontSize=10.sp,lineHeight=12.sp,maxLines=1,color=foreground,fontWeight=if(selected)FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
    @Composable private fun ChipRow(options:List<String>,active:String,select:(String)->Unit){
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            options.forEach{n->
                val selected=n==active
                Box(Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).clip(RoundedCornerShape(8.dp)).selectable(selected=selected,enabled=!busy,role=Role.Button,onClick={commitGesture();select(n)}),contentAlignment=Alignment.Center){
                    Text(n.replace('_',' ').let{if(it==it.uppercase()&&it.length>3)it.lowercase().replaceFirstChar{c->c.titlecase()}else it},Modifier.clip(RoundedCornerShape(6.dp)).background(if(selected)MaterialTheme.colorScheme.primary.copy(alpha=.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.55f)).padding(horizontal=9.dp,vertical=5.dp),fontSize=11.sp,lineHeight=14.sp,maxLines=1,color=if(selected)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    @Composable private fun CompactSlider(value:Float,min:Float,max:Float,enabled:Boolean,onChange:(Float)->Unit,onFinished:(()->Unit)?=null,modifier:Modifier=Modifier){
        Slider(value=value.coerceIn(min,max),onValueChange=onChange,modifier=modifier.heightIn(min=48.dp),enabled=enabled,valueRange=min..max,onValueChangeFinished=onFinished)
    }
    @Composable private fun Param(label:String,value:Float,min:Float=-1f,max:Float=1f,default:Float=0f,change:(Float)->Unit){
        val enabled=!busy&&doc.active()?.let{!it.locked&&it.visible}==true
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
            Text("${(value*100).roundToInt()}",fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
            IconButton({change(default.coerceIn(min,max));commitGesture()},Modifier.size(48.dp),enabled=enabled){Icon(Icons.Default.Refresh,"Reset $label",Modifier.size(16.dp))}
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            IconButton({change((value-.01f).coerceIn(min,max));commitGesture()},Modifier.size(48.dp),enabled=enabled){Icon(Icons.Default.Remove,"Decrease $label",Modifier.size(16.dp))}
            CompactSlider(value,min,max,enabled,change,{commitGesture()},Modifier.weight(1f))
            IconButton({change((value+.01f).coerceIn(min,max));commitGesture()},Modifier.size(48.dp),enabled=enabled){Icon(Icons.Default.Add,"Increase $label",Modifier.size(16.dp))}
        }
    }
    @Composable private fun Adjustments(l:Layer){
        val controls=groups[group].orEmpty()
        var key by remember(group){mutableStateOf(controls.firstOrNull()?.key?:"")}
        val c=controls.find{it.key==key}?:return
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            var categoryMenu by remember{mutableStateOf(false)}
            Box{TextButton({categoryMenu=true}){Text(group,fontSize=12.sp);Icon(Icons.Default.ArrowDropDown,"Adjustment categories",Modifier.size(16.dp))}
                DropdownMenu(expanded=categoryMenu,onDismissRequest={categoryMenu=false}){groups.keys.forEach{g->DropdownMenuItem(text={Text(g)},onClick={commitGesture();group=g;categoryMenu=false})}}
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){controls.forEach{a->
                Box(Modifier.heightIn(min=48.dp).clip(RoundedCornerShape(6.dp)).selectable(selected=a.key==key,enabled=!busy,role=Role.Button,onClick={commitGesture();key=a.key}).padding(horizontal=8.dp),contentAlignment=Alignment.Center){Text(a.label,fontSize=11.sp,color=if(a.key==key)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)}
            }}
        }
        Param(c.label,l.adjustments[c.key]?:0f,c.min,c.max){v->
            // Capture the layer id and parameter key, never silently redirect an in-flight slider gesture.
            if(doc.selected==l.id)update{d->d.editLayer(l.id){a->a.copy(adjustments=if(abs(v)<.00001f)a.adjustments-c.key else a.adjustments+(c.key to v))}}
        }
        TextButton({edit{it.editLayer(l.id){a->a.copy(adjustments=emptyMap())}}}){Text("Reset all adjustments",fontSize=11.sp)}
    }
    @Composable private fun Transform(l:Layer){
        Row(Modifier.horizontalScroll(rememberScrollState())){
            TextButton({edit{it.editLayer{a->a.copy(flipX=!a.flipX)}}}){Text("Flip X")}
            TextButton({edit{it.editLayer{a->a.copy(flipY=!a.flipY)}}}){Text("Flip Y")}
            TextButton({edit{it.editLayer{a->a.copy(x=.5f,y=.5f)}}}){Text("Center")}
            TextButton({edit{it.editLayer{a->a.copy(angle=0f)}}}){Text("Straighten")}
        }
        Text("${(l.width*doc.width).roundToInt()} × ${(l.height*doc.height).roundToInt()} px · ${l.angle.roundToInt()}°",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
    }
    @Composable private fun CropPanel(l:Layer){
        Text("Drag crop handles",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row{TextButton({edit{it.editLayer{a->a.copy(crop=listOf(0f,0f,1f,1f))}}}){Text("Reset crop")};TextButton({chooseTool("Transform")}){Text("Done")}}
    }
    @Composable private fun BlendPanel(l:Layer){
        Param("Opacity",l.opacity,0f,1f,1f,{v->update{it.editLayer{a->a.copy(opacity=v)}}})
        ChipRow(Blend.entries.map{it.name},l.blend.name){n->edit{it.editLayer{a->a.copy(blend=Blend.valueOf(n))}}}
    }
    @Composable private fun SurfacePanel(l:Layer){val s=l.surface;ChipRow(Material.entries.map{it.name},s.material.name){n->edit{it.editLayer{a->a.copy(surface=a.surface.copy(material=Material.valueOf(n)))}}};ChipRow(Ink.entries.map{it.name},s.ink.name){n->edit{it.editLayer{a->a.copy(surface=a.surface.copy(ink=Ink.valueOf(n)))}}};Param("Displacement",s.displacement,0f,1f,.35f,{v->surface{it.copy(displacement=v)}});Param("Texture",s.texture,0f,1f,.7f,{v->surface{it.copy(texture=v)}});Param("Lighting",s.light,0f,1f,.85f,{v->surface{it.copy(light=v)}});Param("Edge integration",s.edge,0f,1f,.15f,{v->surface{it.copy(edge=v)}});Text("Mesh",style=MaterialTheme.typography.labelMedium);var p by remember{mutableIntStateOf(4)};for(y in 0..2){Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){for(x in 0..2){val k=y*3+x;FilterChip(selected=p==k,onClick={commitGesture();p=k},label={Text("${k+1}")})}}};Param("Mesh X",s.mesh[p].x,-.4f,.4f,0f,{v->surface{it.copy(mesh=it.mesh.toMutableList().apply{set(p,get(p).copy(x=v))}.toList())}});Param("Mesh Y",s.mesh[p].y,-.4f,.4f,0f,{v->surface{it.copy(mesh=it.mesh.toMutableList().apply{set(p,get(p).copy(y=v))}.toList())}});TextButton({edit{it.editLayer{a->a.copy(surface=Surface())}}}){Text("Reset surface")}}
    private fun surface(f:(Surface)->Surface)=update{it.editLayer{a->a.copy(surface=f(a.surface))}}
    @Composable private fun MaskPanel(l:Layer){
        Text("Remove background",style=MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button({segment("auto")},Modifier.weight(1f),enabled=!busy){Text("Auto remove")};OutlinedButton({tapCutout=!tapCutout;redraw()},Modifier.weight(1f),enabled=!busy){Text(if(tapCutout)"Cancel tap" else "Tap background")}}
        if(tapCutout)Text("Tap background",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState())){TextButton({segment("logo")}){Text("Logo")};TextButton({segment("sky")}){Text("Sky")};TextButton({edit{it.editLayer{a->a.copy(strokes=emptyList(),maskAsset="")}}}){Text("Reset mask")}}
        Row(verticalAlignment=Alignment.CenterVertically){TextButton({paintArmed=!paintArmed;tapCutout=false;redraw()}){Text(if(paintArmed)"Done refining" else "Refine mask")};TextButton({chooseTool("Transform")}){Text("Select object")}};ChipRow(MaskMode.entries.map{it.name},brushMode.name){brushMode=MaskMode.valueOf(it);paintArmed=true;tapCutout=false}
        Param("Brush size",brushSize,.005f,.2f,.03f,{brushSize=it});Param("Feather",brushFeather,0f,1f,.3f,{brushFeather=it});Param("Tolerance",tolerance,0f,1f,.38f,{tolerance=it})
    }
    @Composable private fun Looks(l:Layer){var category by remember{mutableStateOf("Foto")};ChipRow(photoFilters.map{it.category}.distinct(),category){category=it};val filters=photoFilters.filter{it.category==category};FilterPreviews(l,filters);Param("Filter intensity",l.filterStrength,0f,1f,1f,{v->update{it.editLayer{a->a.copy(filterStrength=v)}}});val names=remember{listOf("None")+(assets.list("luts")?.filter{it.endsWith(".cube")}.orEmpty())};ChipRow(names,l.lut.ifBlank{"None"}){n->edit{it.editLayer{a->a.copy(lut=if(n=="None")"" else n)}}};TextButton({pickLut.launch(arrayOf("*/*"))},enabled=!busy){Text("Import .cube LUT")};Param("LUT intensity",l.lutStrength,0f,1f,1f,{v->update{it.editLayer{a->a.copy(lutStrength=v)}}});Row{TextButton({savePreset(l)}){Text("Save preset")};TextButton({loadPreset()}){Text("Apply preset")}}}
    @Composable private fun FilterPreviews(l:Layer,filters:List<PhotoFilter>){val d=doc;val views=remember(d.id,l.id,l.asset,l.text,l.adjustments,l.raster,l.maskAsset,l.lut,filters){mutableStateMapOf<String,androidx.compose.ui.graphics.ImageBitmap>()};LaunchedEffect(d.id,l.id,l.asset,l.text,l.adjustments,l.raster,l.maskAsset,l.lut,filters){val view=gl?:return@LaunchedEffect;for(filter in filters){if(!isActive)break;val result=CompletableDeferred<androidx.compose.ui.graphics.ImageBitmap?>();renderer.enqueueFrameTask{try{val thumbLayer=l.copy(x=.5f,y=.5f,width=1f,height=1f,angle=0f,flipX=false,flipY=false,visible=true,opacity=1f,blend=Blend.NORMAL,surface=Surface(),crop=listOf(0f,0f,1f,1f),filter=filter.id,filterStrength=1f);val sample=d.copy(width=l.sourceWidth,height=l.sourceHeight,layers=listOf(thumbLayer));result.complete(renderer.thumbnail(sample,112).asImageBitmap())}catch(t:Throwable){result.complete(null)}finally{view.requestRender()}};view.requestRender();withTimeoutOrNull(1500){result.await()}?.let{views[filter.id]=it}}};Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){filters.forEach{f->Column(Modifier.width(66.dp).background(if(l.filter==f.id)MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface).clickable{edit{it.editLayer{a->a.copy(filter=f.id)}}}.padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally){views[f.id]?.let{Image(it,null,Modifier.size(58.dp))}?:Box(Modifier.size(58.dp));Text(f.name,fontSize=10.sp,maxLines=1)}}}}
    private fun savePreset(l:Layer){getSharedPreferences("presets",MODE_PRIVATE).edit().putString("last",org.json.JSONObject(l.adjustments).toString()).apply();show("Preset saved")}
    private fun loadPreset(){val s=getSharedPreferences("presets",MODE_PRIVATE).getString("last",null)?:run{show("No saved preset");return};val j=org.json.JSONObject(s);edit{it.editLayer{a->a.copy(adjustments=j.keys().asSequence().associateWith{j.getDouble(it).toFloat()})}}}
    @Composable private fun LayerList(){Column(Modifier.fillMaxWidth().heightIn(max=280.dp).verticalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surface).padding(8.dp)){
        doc.layers.asReversed().forEach{l->Row(Modifier.fillMaxWidth().background(if(l.id==doc.selected)MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface).heightIn(min=48.dp).clickable{select(l.id)},verticalAlignment=Alignment.CenterVertically){Icon(if(l.text!=null)Icons.Default.TextFields else Icons.Default.Image,null,Modifier.padding(8.dp).size(18.dp));Text(l.name,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,maxLines=1);if(l.locked)Icon(Icons.Default.Lock,null);if(!l.visible)Icon(Icons.Default.VisibilityOff,null)}}
        Row(Modifier.horizontalScroll(rememberScrollState())){TextButton({edit{it.setVisible()}}){Text("Visibility")};TextButton({edit{it.setLock()}}){Text("Lock")};TextButton({edit{it.duplicate()}}){Text("Duplicate")};TextButton({edit{it.reorder(1)}}){Text("Up")};TextButton({edit{it.reorder(-1)}}){Text("Down")};TextButton({edit{it.remove()}}){Text("Delete")}}
    }}
    @Composable private fun SizeDialog(w:Int,h:Int,close:()->Unit,apply:(Int,Int)->Unit){var width by remember{mutableStateOf(w.toString())};var height by remember{mutableStateOf(h.toString())};val x=width.toIntOrNull();val y=height.toIntOrNull();AlertDialog(onDismissRequest=close,title={Text("Canvas size")},text={Column{OutlinedTextField(width,{width=it},label={Text("Width")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));OutlinedTextField(height,{height=it},label={Text("Height")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));Text("Export limit: 16 MP",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}},confirmButton={TextButton({apply(x!!,y!!)},enabled=x!=null&&y!=null&&x in 1..24000&&y in 1..24000){Text("Apply")}},dismissButton={TextButton(close){Text("Cancel")}})}
    @Composable private fun TextDialog(title:String,initial:String,close:()->Unit,apply:(String)->Unit){var value by remember{mutableStateOf(initial)};AlertDialog(onDismissRequest=close,title={Text(title)},text={OutlinedTextField(value,{value=it},modifier=Modifier.fillMaxWidth())},confirmButton={TextButton({apply(value)}){Text("Apply")}},dismissButton={TextButton(close){Text("Cancel")}})}
    @Composable private fun ExportDialog(close:()->Unit,apply:(String,Int,Boolean)->Unit){
        var f by remember{mutableStateOf("PNG")};var q by remember{mutableFloatStateOf(.95f)}
        val canGallery=f!="Project"&&Build.VERSION.SDK_INT>=29
        AlertDialog(onDismissRequest=close,title={Text("Export")},text={Column{
            ChipRow(listOf("PNG","JPEG","WebP","Project"),f){f=it}
            if(f=="JPEG"||f=="WebP"){Text("Quality ${(q*100).roundToInt()}%");CompactSlider(q,.1f,1f,true,{q=it},modifier=Modifier.fillMaxWidth())}
            Text(if(f=="Project")"Editable project" else "${doc.width} × ${doc.height}",style=MaterialTheme.typography.bodyMedium)
            if(canGallery){Spacer(Modifier.height(10.dp));Button({apply(f,(q*100).roundToInt(),true)},Modifier.fillMaxWidth()){Icon(Icons.Default.Download,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text("Save to gallery")}}
        }},confirmButton={TextButton({apply(f,(q*100).roundToInt(),false)}){Text("Save as…")}},dismissButton={TextButton(close){Text("Cancel")}})
    }
    private var last=Point(0f,0f);private var distance=0f;private var multi=false;private var stroke:Stroke?=null;private var lastTap=0L
    private fun viewport(w:Int,h:Int):Point {val scale=min(w.toFloat()/doc.width,h.toFloat()/doc.height)*renderer.zoom;return Point((doc.width*scale).coerceAtLeast(1f),(doc.height*scale).coerceAtLeast(1f))}
    private fun point(w:Int,h:Int,x:Float,y:Float):Point {val v=viewport(w,h);return Point((x-w/2f-renderer.pan.x)/v.x+.5f,(y-h/2f-renderer.pan.y)/v.y+.5f)}
    private fun screen(w:Int,h:Int,p:Point):Point{val v=viewport(w,h);return Point((p.x-.5f)*v.x+w/2f+renderer.pan.x,(p.y-.5f)*v.y+h/2f+renderer.pan.y)}
    private fun visualLocal(l:Layer,p:Point):Point {val q=layerPoint(l,doc,p);return Point(if(l.flipX)1-q.x else q.x,if(l.flipY)1-q.y else q.y)}
    private fun documentPoint(l:Layer,q:Point):Point{
        val x=(q.x-.5f)*l.width*doc.width;val y=(q.y-.5f)*l.height*doc.height;val a=l.angle*PI/180
        return Point(l.x+((x*cos(a)-y*sin(a))/doc.width).toFloat(),l.y+((x*sin(a)+y*cos(a))/doc.height).toFloat())
    }
    private fun bounds(l:Layer):List<Point>{
        val c=l.crop;val left=if(l.flipX)1-c[2] else c[0];val right=if(l.flipX)1-c[0] else c[2];val top=if(l.flipY)1-c[3] else c[1];val bottom=if(l.flipY)1-c[1] else c[3];val cx=(left+right)/2;val cy=(top+bottom)/2
        return listOf(Point(left,top),Point(cx,top),Point(right,top),Point(right,cy),Point(right,bottom),Point(cx,bottom),Point(left,bottom),Point(left,cy)).map{documentPoint(l,it)}
    }
    private fun layerHandles(l:Layer,w:Int,h:Int):List<Point>{
        if(tool=="Surface")return l.surface.mesh.mapIndexed{i,q->screen(w,h,documentPoint(l,Point((i%3)/2f+q.x,(i/3)/2f+q.y)))}
        val b=bounds(l).map{screen(w,h,it)}
        val top=b[1];val center=screen(w,h,Point(l.x,l.y));val len=hypot(top.x-center.x,top.y-center.y).coerceAtLeast(1f);val offset=32*resources.displayMetrics.density
        return b+Point(top.x+(top.x-center.x)*offset/len,top.y+(top.y-center.y)*offset/len)
    }
    private fun hitLayer(p:Point):Layer? {
        val candidates=doc.layers.asReversed().filter{l->
            if(!l.visible||l.opacity<=0f)false else{val q=layerPoint(l,doc,p);q.x in l.crop[0]..l.crop[2]&&q.y in l.crop[1]..l.crop[3]}
        }
        return candidates.firstOrNull{l->
            val q=layerPoint(l,doc,p);val data=hitCache[hitKey(doc,l)] ?: return@firstOrNull true
            val near=listOf(q,Point(q.x-.015f,q.y),Point(q.x+.015f,q.y),Point(q.x,q.y-.015f),Point(q.x,q.y+.015f))
            if(near.none{data.image.at(it)>=20&&(data.mask?.at(it)?:255)>=20})return@firstOrNull false
            // Last nearby mask stroke wins; the source alpha is always respected.
            val radiusScale=min(l.sourceWidth,l.sourceHeight).toFloat()
            val last=l.strokes.asReversed().firstOrNull{st->st.points.any{v->hypot((q.x-v.x)*l.sourceWidth,(q.y-v.y)*l.sourceHeight)<st.radius*radiusScale}}
            when(last?.mode){MaskMode.ERASE->false;MaskMode.RESTORE->true;else->true}
        } ?: candidates.firstOrNull{it.id==doc.selected}
    }
    private fun findHandle(l:Layer,w:Int,h:Int,x:Float,y:Float):Int{
        if(l.locked||!l.visible||tool !in listOf("Transform","Crop","Surface"))return -1
        val b=layerHandles(l,w,h);val candidates=if(tool=="Crop")b.indices.filter{it<8} else b.indices.toList()
        return candidates.minByOrNull{hypot(b[it].x-x,b[it].y-y)}?.takeIf{hypot(b[it].x-x,b[it].y-y)<=24*resources.displayMetrics.density}?:-1
    }
    private inner class SelectionOverlay:View(this@MainActivity){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val density=resources.displayMetrics.density
        private fun line(c:AndroidCanvas,a:Point,b:Point){c.drawLine(a.x,a.y,b.x,b.y,paint)}
        override fun onDraw(c:AndroidCanvas){
            super.onDraw(c);val l=doc.active()?:return
            if(compare||!l.visible||tool=="View"||paintArmed||tapCutout||sourcePicking||pickColorTarget.isNotEmpty())return
            val b=bounds(l).map{screen(width,height,it)}
            paint.color=if(l.locked)0xffa7adb5.toInt() else 0xff8ecbff.toInt();paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f*density
            val path=Path().apply{moveTo(b[0].x,b[0].y);for(i in listOf(2,4,6))lineTo(b[i].x,b[i].y);close()};c.drawPath(path,paint)
            if(l.locked||tool !in listOf("Transform","Crop","Surface"))return
            val handles=layerHandles(l,width,height)
            if(tool=="Surface"){for(i in 0..8){if(i%3<2)line(c,handles[i],handles[i+1]);if(i/3<2)line(c,handles[i],handles[i+3])}}
            if(tool=="Transform")line(c,handles[1],handles[8])
            handles.forEachIndexed{i,p->if(tool!="Crop"||i<8){paint.style=Paint.Style.FILL;paint.color=0xff131922.toInt();c.drawCircle(p.x,p.y,7*density,paint);paint.style=Paint.Style.STROKE;paint.color=0xffa0d3ff.toInt();paint.strokeWidth=2*density;c.drawCircle(p.x,p.y,7*density,paint)}}
        }
        override fun onTouchEvent(event:MotionEvent):Boolean{touch(width,height,event);if(event.actionMasked==MotionEvent.ACTION_UP)performClick();return true}
        override fun performClick():Boolean{super.performClick();return true}
    }
    private fun applyDrag(g:CanvasDrag,p:Point){
        val l=g.layer;val dx=p.x-g.start.x;val dy=p.y-g.start.y;val h=g.handle
        val q=visualLocal(l,p);val start=visualLocal(l,g.start)
        val deltaX=q.x-start.x;val deltaY=q.y-start.y
        val left=h in listOf(0,6,7);val right=h in listOf(2,3,4);val top=h in listOf(0,1,2);val bottom=h in listOf(4,5,6)
        val next=when(g.mode){
            "crop"->{val b=l.crop.toMutableList();val mx=if(l.flipX)-deltaX else deltaX;val my=if(l.flipY)-deltaY else deltaY
                if(left||right){val i=if(left!=l.flipX)0 else 2;b[i]=(b[i]+mx).coerceIn(if(i==0)0f else b[0]+.02f,if(i==0)b[2]-.02f else 1f)}
                if(top||bottom){val i=if(top!=l.flipY)1 else 3;b[i]=(b[i]+my).coerceIn(if(i==1)0f else b[1]+.02f,if(i==1)b[3]-.02f else 1f)}
                l.copy(crop=b.toList())
            }
            "mesh"->{val m=l.surface.mesh.toMutableList();val o=m[h];m[h]=Point((o.x+deltaX).coerceIn(-.4f,.4f),(o.y+deltaY).coerceIn(-.4f,.4f));l.copy(surface=l.surface.copy(mesh=m.toList()))}
            "rotate"->{val a=atan2((g.start.y-l.y)*doc.height,(g.start.x-l.x)*doc.width);val b=atan2((p.y-l.y)*doc.height,(p.x-l.x)*doc.width);l.copy(angle=(l.angle+(b-a)*180f/PI.toFloat()+540f)%360f-180f)}
            "resize","stretch"->{
                val b=l.crop;val lo=if(l.flipX)1-b[2] else b[0];val hi=if(l.flipX)1-b[0] else b[2];val to=if(l.flipY)1-b[3] else b[1];val bo=if(l.flipY)1-b[1] else b[3]
                val spanX=(hi-lo).coerceAtLeast(.02f);val spanY=(bo-to).coerceAtLeast(.02f)
                var sx=if(left||right)1+(if(left)-deltaX else deltaX)/spanX else 1f
                var sy=if(top||bottom)1+(if(top)-deltaY else deltaY)/spanY else 1f
                if(g.mode=="resize"){
                    val wx=spanX*l.width*doc.width;val hy=spanY*l.height*doc.height
                    val common=(sx*wx*wx+sy*hy*hy)/(wx*wx+hy*hy).coerceAtLeast(.0001f)
                    val minScale=max(.015f/l.width,.015f/l.height);val maxScale=min(8f/l.width,8f/l.height).coerceAtLeast(minScale)
                    sx=common.coerceIn(minScale,maxScale);sy=sx
                }else{sx=sx.coerceIn(.015f/l.width,8f/l.width);sy=sy.coerceIn(.015f/l.height,8f/l.height)}
                val anchorX=if(left)hi else if(right)lo else .5f
                val anchorY=if(top)bo else if(bottom)to else .5f
                val center=documentPoint(l,Point(.5f+(1-sx)*(anchorX-.5f),.5f+(1-sy)*(anchorY-.5f)))
                l.copy(x=center.x,y=center.y,width=l.width*sx,height=l.height*sy)
            }
            else->{val nx=l.x+dx;val ny=l.y+dy;l.copy(x=nx.coerceIn(-4f,5f),y=ny.coerceIn(-4f,5f))}
        }
        if(next!=l||doc.active()!=l)update{it.editLayer(l.id){next}}
    }
    private fun sampleColor(p:Point,target:String){val view=gl?:return;val d=doc;renderer.enqueueFrameTask{try{val b=renderer.thumbnail(d,512);val c=try{b.getPixel((p.x*b.width).toInt().coerceIn(0,b.width-1),(p.y*b.height).toInt().coerceIn(0,b.height-1))}finally{b.recycle()};runOnUiThread{sampledColor=c;if(target=="brush")rasterColor=c else if(doc.id==d.id&&doc.selected==d.selected)edit{it.editLayer{a->a.copy(textColor=c)}}}}catch(t:Throwable){runOnUiThread{show("Color sample failed")}}finally{view.requestRender()}};view.requestRender()}
    private fun touch(w:Int,h:Int,e:MotionEvent){
        if(busy)return
        val x=e.x;val y=e.y;val p=point(w,h,x,y)
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                last=Point(x,y);multi=false;distance=0f;stroke=null;rasterStroke=null;drag=null;pinchLayer=false
                val l=doc.active()
                if(pickColorTarget.isNotEmpty()){val target=pickColorTarget;pickColorTarget="";multi=true;sampleColor(p,target);return}
                if(compare){exitCompare();redraw()}
                if(tool=="View")return
                if((tool=="Mask"||tool=="Brush")&&(paintArmed||tapCutout||sourcePicking)){
                    if(l==null||l.locked||!l.visible||l.text!=null)return
                    val q=layerPoint(l,doc,p)
                    if(q.x !in l.crop[0]..l.crop[2]||q.y !in l.crop[1]..l.crop[3])return
                    if(tool=="Mask"&&tapCutout){tapCutout=false;multi=true;segment("tap",q);return}
                    if(tool=="Brush"){if(sourcePicking){sourcePicking=false;rasterSource=q;multi=true;return};rasterStroke=RasterStroke(listOf(q),brushSize,rasterMode,rasterColor,rasterStrength,rasterSource);update{it.editLayer(l.id){a->a.copy(raster=a.raster+rasterStroke!!)}}}
                    else{stroke=Stroke(listOf(q),brushSize,brushMode,brushFeather);update{it.editLayer(l.id){a->a.copy(strokes=a.strokes+stroke!!)}}}
                    return
                }
                val handle=if(l!=null)findHandle(l,w,h,x,y)else -1
                if(l!=null&&handle>=0){
                    val mode=when{tool=="Crop"->"crop";tool=="Surface"->"mesh";handle==8->"rotate";handle%2==0->"resize";else->"stretch"}
                    drag=CanvasDrag(l,p,mode,handle);return
                }
                val hit=hitLayer(p)
                if(hit!=null){
                    val changed=hit.id!=doc.selected
                    select(hit.id)
                    if(changed){
                        if(hit.text!=null){if(tool !in listOf("Transform","Text","Crop","Blend"))tool="Text"}
                        else if(tool=="Text")tool="Transform"
                        redraw()
                    }
                    if(!hit.locked&&tool!="Crop"&&(tool=="Transform"||hit.id!=doc.layers.firstOrNull()?.id))drag=CanvasDrag(hit,p,"move")
                }
                // Empty space pans the canvas without losing the current edit target.
            }
            MotionEvent.ACTION_POINTER_DOWN->{
                if(e.pointerCount!=2)return
                val transform=drag!=null&&tool=="Transform"&&doc.active()?.locked==false&&doc.layers.size>1
                if(!transform){if(stroke!=null||rasterStroke!=null)cancel() else commitGesture()}
                stroke=null;rasterStroke=null;drag=null;multi=true;pinchLayer=transform
                val dx=e.getX(1)-e.getX(0);val dy=e.getY(1)-e.getY(0)
                distance=hypot(dx,dy);pinchAngle=atan2(dy,dx);last=Point((e.getX(0)+e.getX(1))/2,(e.getY(0)+e.getY(1))/2)
            }
            MotionEvent.ACTION_MOVE->{
                if(e.pointerCount>=2){
                    val dx=e.getX(1)-e.getX(0);val dy=e.getY(1)-e.getY(0);val n=hypot(dx,dy);val a=atan2(dy,dx)
                    val center=Point((e.getX(0)+e.getX(1))/2,(e.getY(0)+e.getY(1))/2)
                    if(distance>0&&n>0){
                        val v=viewport(w,h);val scale=(n/distance).coerceIn(.5f,2f)
                        if(pinchLayer){update{it.editLayer{l->l.copy(x=(l.x+(center.x-last.x)/v.x).coerceIn(-4f,5f),y=(l.y+(center.y-last.y)/v.y).coerceIn(-4f,5f),width=(l.width*scale).coerceIn(.015f,8f),height=(l.height*scale).coerceIn(.015f,8f),angle=(l.angle+(a-pinchAngle)*180f/PI.toFloat()+540f)%360f-180f)}}}
                        else{val old=point(w,h,last.x,last.y);renderer.zoom=(renderer.zoom*scale).coerceIn(1f,8f);val nv=viewport(w,h);renderer.pan=Point(center.x-w/2f-(old.x-.5f)*nv.x,center.y-h/2f-(old.y-.5f)*nv.y);redraw()}
                    }
                    distance=n;pinchAngle=a;last=center;multi=true
                }else if(!multi){
                    val l=doc.active()
                    if(tool=="Brush"&&l!=null&&rasterStroke!=null){val q=layerPoint(l,doc,p);val st=rasterStroke!!;if(hypot(q.x-st.points.last().x,q.y-st.points.last().y)>.003){val n=st.copy(points=st.points+q);rasterStroke=n;update{it.editLayer(l.id){a->a.copy(raster=a.raster.dropLast(1)+n)}}}}
                    else if(tool=="Mask"&&l!=null&&stroke!=null){val q=layerPoint(l,doc,p);val st=stroke!!;if(hypot(q.x-st.points.last().x,q.y-st.points.last().y)>.002){val n=st.copy(points=st.points+q);stroke=n;update{it.editLayer(l.id){a->a.copy(strokes=a.strokes.dropLast(1)+n)}}}}
                    else if(drag!=null){val g=drag!!;val v=viewport(w,h);if(history.inTransaction||hypot((p.x-g.start.x)*v.x,(p.y-g.start.y)*v.y)>3*resources.displayMetrics.density)applyDrag(g,p)}
                    else if(renderer.zoom>1f){renderer.pan=Point(renderer.pan.x+x-last.x,renderer.pan.y+y-last.y);redraw()}
                    last=Point(x,y)
                }
            }
            MotionEvent.ACTION_POINTER_UP->{distance=0f;multi=true;pinchLayer=false;commitGesture()}
            MotionEvent.ACTION_UP->{val was=history.inTransaction;commitGesture();stroke=null;rasterStroke=null;drag=null;pinchLayer=false;if(!multi&&!was&&e.eventTime-lastTap<300&&tool=="View"){renderer.zoom=1f;renderer.pan=Point(0f,0f);redraw()};lastTap=e.eventTime;multi=false}
            MotionEvent.ACTION_CANCEL->{cancel();stroke=null;rasterStroke=null;drag=null;pinchLayer=false;multi=false;distance=0f}
        }
    }
}
