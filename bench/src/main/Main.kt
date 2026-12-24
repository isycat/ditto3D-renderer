@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)
import com.isycat.ditto3d.renderer.*
import dm.*
import kotlinx.cinterop.*
import platform.posix.fopen
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fwrite
import kotlin.math.*
import kotlin.time.TimeSource

val clock = TimeSource.Monotonic
fun ms(m: TimeSource.Monotonic.ValueTimeMark) = m.elapsedNow().inWholeNanoseconds / 1e6
fun report(l: String, t: List<Double>) { val s = t.sorted(); println("${l.padEnd(44)} min ${(s[0]*1000).roundToInt()/1000.0}  median ${(s[s.size/2]*1000).roundToInt()/1000.0}") }
fun peak(): Long = peak_raw() / (if (Platform.osFamily==OsFamily.MACOSX) 1048576 else 1024)

fun norm(a: FloatArray): FloatArray { val l = sqrt(a[0]*a[0]+a[1]*a[1]+a[2]*a[2]); return floatArrayOf(a[0]/l,a[1]/l,a[2]/l) }
fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])
fun dot(a: FloatArray, b: FloatArray) = a[0]*b[0]+a[1]*b[1]+a[2]*b[2]
fun frame(w: Int, h: Int, angle: Float, dist: Float = 3.2f, y: Float = 0f, shading: Shading = Shading.STUDIO, channel: Channel? = null, bloom: Boolean = false, disp: Float = 0f): Frame {
  val eye = floatArrayOf(dist*sin(angle), y, dist*cos(angle)); val dir = norm(eye); val right = norm(cross(floatArrayOf(0f,1f,0f),dir)); val up = cross(dir,right)
  val t = 1f/tan((45.0*PI/180*0.5).toFloat()); val near=0.05f; val far=100f
  val zz=(far+near)/(near-far); val zw=2f*far*near/(near-far)
  fun row(a: FloatArray, s: Float) = floatArrayOf(a[0]*s,a[1]*s,a[2]*s,-dot(a,eye)*s)
  val x=row(right,t/(w.toFloat()/h)); val yy=row(up,t); val z=row(dir,1f)
  val m=FloatArray(16); for (c in 0..3) { m[c*4]=x[c]; m[c*4+1]=yy[c]; m[c*4+2]=zz*z[c]+zw*(if(c==3)1f else 0f); m[c*4+3]=-z[c] }
  val bg=floatArrayOf(0.05f,0.05f,0.07f,1f)
  return Frame(w,h,Camera(m,eye,dir,right,up,sqrt(dot(eye,eye))),Background(bg,floatArrayOf(0.15f,0.1f,0.07f,1f)),
    Grid(1f,10f,floatArrayOf(10f,10f),floatArrayOf(0f,0f),floatArrayOf(0.3f,0.3f,0.35f,1f),floatArrayOf(0.9f,0.25f,0.25f,1f),floatArrayOf(0.25f,0.45f,0.9f,1f)),
    floatArrayOf(0.55f,0.45f,0.95f,1f),shading,channel,bloom,disp)
}

interface Drawer {
  val name: String
  fun sync(id: ULong); fun remove(id: ULong)
  fun tex(id: Long, size: Int, px: IntArray, colour: Boolean); fun texRect(id: Long, size: Int, px: IntArray, a: Area)
  fun render(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray)
  fun pipelined(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray)
  fun flush(out: ByteArray); fun sent(): Long
}
class Overlays5(val tris: FloatArray = FloatArray(0), val planes: FloatArray = FloatArray(0), val lines: FloatArray = FloatArray(0), val points: FloatArray = FloatArray(0), val top: FloatArray = FloatArray(0), val topPts: FloatArray = FloatArray(0), val v: Long = 1) {
  val new = Overlays(OverlayVertices(tris,v),OverlayVertices(planes,v),OverlayVertices(lines,v),OverlayVertices(points,v),OverlayVertices(top,v),OverlayVertices(topPts,v))
}

class New(val scene: CPointer<cnames.structs.DmScene>) : Drawer {
  val errors = mutableListOf<String>()
  val r = Renderer.open { println("WEBGPU: $it") }!!; val reader = FrameReader(r)
  val states = HashMap<ULong, ULong>(); var bytes = 0L
  override val name get() = r.name
  override fun sync(id: ULong) = memScoped {
    val u = alloc<DmMeshUpload>(); if (dm_mesh_take_upload(scene, id, states[id] ?: 0uL, u.ptr) == 0) return@memScoped
    states[id] = u.state
    if (u.mode == DM_UPLOAD_NONE) return@memScoped
    val vb = u.vertex_count.toLong()*48; val v = MemoryView(u.vertices!!, vb)
    fun ranges(p: CPointer<DmDirtyRange>?, n: UInt) = List(n.toInt()) { val s = p!![it].start.toInt(); s until s + p[it].count.toInt() }
    val vr = ranges(u.vertex_ranges, u.vertex_range_count)
    if (u.mode == DM_UPLOAD_RANGES && u.indices == null) { bytes += vr.sumOf { it.count().toLong()*48 }; r.updateVertices(id.toLong(), v, vr); return@memScoped }
    val runs = List(u.run_count.toInt()) { val x = u.runs!![it]; MaterialRun(x.slot.toInt(), x.first_index.toInt(), x.index_count.toInt()) }
    val data = MeshData(v, u.vertex_count.toInt(), MemoryView(u.indices!!, u.index_count.toLong()*4), u.index_count.toInt(), runs)
    if (u.mode == DM_UPLOAD_WHOLE) { bytes += vb; r.setMesh(id.toLong(), data) } else { bytes += vr.sumOf { (it.last-it.first+1).toLong()*48 }; r.updateMesh(id.toLong(), data, MeshChange(vr, ranges(u.index_ranges, u.index_range_count))) }
  }
  override fun remove(id: ULong) { r.removeMesh(id.toLong()); states.remove(id) }
  override fun tex(id: Long, size: Int, px: IntArray, colour: Boolean) = px.usePinned { r.setTexture(id, size, size, MemoryView(it.addressOf(0), px.size*4L), colour) }
  override fun texRect(id: Long, size: Int, px: IntArray, a: Area) = px.usePinned { r.updateTexture(id, MemoryView(it.addressOf(0), px.size*4L), listOf(a)) }
  fun syncAll(d: List<MeshDraw>) { for (x in d) sync(x.mesh.toULong()) }
  override fun render(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray) { syncAll(d); out.usePinned { reader.render(f, d, o.new, PixelTarget(it.addressOf(0), out.size.toLong())) } }
  override fun pipelined(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray) { syncAll(d); out.usePinned { reader.renderPipelined(f, d, o.new, PixelTarget(it.addressOf(0), out.size.toLong())) } }
  override fun flush(out: ByteArray) { out.usePinned { reader.flush(PixelTarget(it.addressOf(0), out.size.toLong())) } }
  override fun sent() = bytes
}

class Old(val scene: CPointer<cnames.structs.DmScene>) : Drawer {
  val g = dm_gpu_create()!!; val colour = HashSet<Long>(); var rev = 1uL
  override val name = "today's"
  override fun sync(id: ULong) { dm_gpu_sync_mesh(g, scene, id) }
  override fun remove(id: ULong) = dm_gpu_remove_mesh(g, id)
  override fun tex(id: Long, size: Int, px: IntArray, colour: Boolean) { if (colour && this.colour.add(id)) dm_gpu_mark_colour_texture(g, id.toULong()); px.usePinned { dm_gpu_upload_texture_bgra(g, id.toULong(), size.toUInt(), size.toUInt(), it.addressOf(0).reinterpret(), rev++) } }
  override fun texRect(id: Long, size: Int, px: IntArray, a: Area) { px.usePinned { dm_gpu_upload_texture_rect_bgra(g, id.toULong(), size.toUInt(), size.toUInt(), a.x.toUInt(), a.y.toUInt(), a.width.toUInt(), a.height.toUInt(), it.addressOf(0).reinterpret(), rev++) } }
  fun go(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray, pipe: Boolean) = memScoped {
    val fd = alloc<DmGpuFrameDesc>(); fd.width=f.width.toUInt(); fd.height=f.height.toUInt()
    val c=f.camera; for (i in 0..15) fd.view_proj[i]=c.viewProjection[i]
    for (i in 0..2) { fd.camera_pos[i]=c.position[i]; fd.camera_view_dir[i]=c.viewDirection[i]; fd.camera_right[i]=c.right[i]; fd.camera_up[i]=c.up[i] }
    fd.camera_ortho=0u; fd.camera_distance=c.distance; val gr=f.grid!!
    fd.grid_minor_step=gr.step; fd.grid_fade_radius=gr.fadeRadius; for (i in 0..1) { fd.grid_half_size[i]=gr.halfSize[i]; fd.grid_center_xz[i]=gr.centre[i] }
    fd.shading_mode=f.shading.ordinal or ((f.displacement*10000).roundToInt() shl 8); fd.channel_solo=f.channel?.let{it.ordinal+1}?:0; fd.show_grid=1u; fd.bloom=if(f.bloom)1u else 0u
    for (i in 0..3) { fd.top_color[i]=f.background.top[i]; fd.bottom_color[i]=f.background.bottom[i]; fd.outline_color[i]=f.outline[i]; fd.grid_line_color[i]=gr.lines[i]; fd.grid_axis_x_color[i]=gr.axisX[i]; fd.grid_axis_z_color[i]=gr.axisZ[i] }
    val arr=allocArray<DmGpuMeshDraw>(d.size)
    d.forEachIndexed { i,x -> arr[i].mesh_id=x.mesh.toULong(); arr[i].selected=if(x.selected)1u else 0u; arr[i].opacity=x.opacity; arr[i].slot_count=x.materials.size.toUInt()
      arr[i].slots_ptr=allocArray<DmGpuMaterialSlot>(x.materials.size).also { s -> x.materials.forEachIndexed { j,m -> s[j].base_tex_key=m.baseColour.toULong(); s[j].aorm_tex_key=m.surface.toULong(); s[j].emissive_tex_key=m.emission.toULong(); s[j].normal_tex_key=m.normal.toULong(); s[j].openpbr_tex_key=m.lobes.toULong(); s[j].udim_cols=m.columns; s[j].udim_rows=m.rows } } }
    val gens=alloc<DmGpuOverlayGenerations>(); val v=o.v.toULong(); gens.depth_lines_gen=v; gens.overlay_lines_gen=v; gens.depth_points_gen=v; gens.overlay_points_gen=v; gens.sym_planes_gen=v; gens.depth_tris_gen=v
    dm_gpu_set_overlay_generations(g, gens.ptr)
    val od=alloc<DmGpuOverlayDesc>(); val pins=mutableListOf<Pinned<FloatArray>>()
    fun p(a: FloatArray)= if (a.isEmpty()) null else a.pin().also(pins::add).addressOf(0)
    od.depth_line_verts=p(o.lines); od.depth_line_vert_count=(o.lines.size/7).toUInt(); od.overlay_line_verts=p(o.top); od.overlay_line_vert_count=(o.top.size/7).toUInt()
    od.depth_point_verts=p(o.points); od.depth_point_vert_count=(o.points.size/10).toUInt(); od.overlay_point_verts=p(o.topPts); od.overlay_point_vert_count=(o.topPts.size/10).toUInt()
    od.sym_plane_verts=p(o.planes); od.sym_plane_vert_count=(o.planes.size/12).toUInt(); od.depth_tri_verts=p(o.tris); od.depth_tri_vert_count=(o.tris.size/7).toUInt()
    out.usePinned { val q=it.addressOf(0).reinterpret<UByteVar>(); val r = if (pipe) dm_gpu_render_frame_pipelined(g,scene,fd.ptr,arr,d.size.toUInt(),od.ptr,q,out.size.toUInt()) else dm_gpu_render_frame(g,scene,fd.ptr,arr,d.size.toUInt(),od.ptr,q,out.size.toUInt()); check(r>=0) }
    pins.forEach{it.unpin()}
  }
  override fun render(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray) = go(f,d,o,out,false)
  override fun pipelined(f: Frame, d: List<MeshDraw>, o: Overlays5, out: ByteArray) = go(f,d,o,out,true)
  override fun flush(out: ByteArray) { out.usePinned { dm_gpu_flush_readback(g, it.addressOf(0).reinterpret(), out.size.toUInt()) } }
  override fun sent(): Long = memScoped { val s=alloc<DmGpuViewportStats>(); dm_gpu_get_stats(g,s.ptr); s.vbo_bytes_uploaded.toLong() }
}
fun dab(scene: CPointer<cnames.structs.DmScene>, id: ULong, a: Float) = memScoped {
  val p=alloc<DmBrushParams>(); p.kind=0u; p.falloff=0u; p.radius=0.1f; p.strength=0.4f
  val x=sin(a); val z=cos(a); dm_sculpt_begin_stroke(scene,id,0u,x,0f,z); dm_sculpt_dab(scene,id,x,0f,z,x,0f,z,p.ptr); dm_sculpt_end_stroke(scene,id)
}
fun main(args: Array<String>) {
  if (args[0]=="compare") return compare()
  val new = args[0]=="new"; val sub=args[1].toInt(); val w=args[2].toInt(); val h=args[3].toInt(); val n=args[4].toInt()
  val scene=dm_scene_create()!!; val id=dm_mesh_create_icosphere(scene,1f,sub.toUInt()); dm_mesh_set_mode(scene,id,2u)
  dab(scene,id,3f)
  println("peak memory with the mesh alone: ${peak()} MiB")
  val g: Drawer = if (new) New(scene) else Old(scene); println("${g.name} sub $sub ${w}x$h")
  val out=ByteArray(w*h*4); val none=Overlays5(); val one=listOf(MeshDraw(id.toLong()))
  g.render(frame(w,h,0f),one,none,out); println("peak memory with the mesh drawn: ${peak()} MiB")
  report("whole mesh, upload", List(8){ g.remove(id); val t=clock.markNow(); g.sync(id); ms(t).also{ g.render(frame(w,h,0f),one,none,out) } })
  val s=mutableListOf<Double>(); val dr=mutableListOf<Double>(); val b=g.sent()
  for (i in 0 until n) { dab(scene,id,i*0.05f); val t=clock.markNow(); g.sync(id); s+=ms(t); g.render(frame(w,h,0f),one,none,out); dr+=ms(t) }
  println("sent per dab: ${(g.sent()-b)/n/1024} KiB"); report("brush dab, upload",s); report("brush dab, upload and frame",dr)
  fun orbit(d: List<MeshDraw>, pipe: Boolean)= List(n){ val f=frame(w,h,it*0.05f); val t=clock.markNow(); if(pipe) g.pipelined(f,d,none,out) else g.render(f,d,none,out); ms(t) }.also{ g.flush(out) }
  fun calling(d: List<MeshDraw>)= List(n){ val f=frame(w,h,it*0.05f); val t=clock.markNow(); g.pipelined(f,d,none,out); ms(t).also{ g.flush(out) } }
  report("orbit, one mesh, waiting",orbit(one,false)); report("orbit, one mesh, pipelined",orbit(one,true)); report("calling thread, one mesh",calling(one))
  report("orbit, one selected mesh, waiting",orbit(listOf(MeshDraw(id.toLong(),selected=true)),false))
  val many=List(500){ MeshDraw(dm_mesh_create_icosphere(scene,0.02f,0u).toLong()) }
  g.render(frame(w,h,0f),many,none,out); report("orbit, 500 small meshes, waiting",orbit(many,false)); report("calling thread, 500 small meshes",calling(many))
  val T=4096; val px=IntArray(T*T){ 0xFF000000.toInt() or ((it*-1640531535) ushr 8) }
  val painted=listOf(MeshDraw(many[0].mesh,listOf(Material(11,12,13,14))))
  report("four whole 4K textures and frame",List(3){ val t=clock.markNow(); for(k in 11L..14L) g.tex(k,T,px,k==11L); g.render(frame(w,h,0f),painted,none,out); ms(t) })
  for (side in listOf(64,384,704)) { val u=mutableListOf<Double>(); val f=mutableListOf<Double>()
    for (i in 0 until n) { val at=i*97%(T-side); val t=clock.markNow(); for(k in 11L..14L) g.texRect(k,T,px,Area(at,at,side,side)); u+=ms(t); g.render(frame(w,h,0f),painted,none,out); f+=ms(t) }
    report("$side px painted in four textures, upload",u); report("$side px painted in four textures, and frame",f) }
  println("peak memory at the end: ${peak()} MiB")
}
fun compare() {
  val W=480; val H=360
  fun setup(new: Boolean): Pair<Drawer, List<Long>> { val scene=dm_scene_create()!!; val a=dm_mesh_create_icosphere(scene,1f,5u); val b=dm_mesh_create_cube(scene,1.2f); dm_uv_project_spherical(scene,a); dm_uv_project_box(scene,b,1f); dab(scene,a,0.3f)
    val g: Drawer=if(new) New(scene) else Old(scene); val S=512
    g.tex(1,S,IntArray(S*S){ val x=it%S; val y=it/S; if((x/16+y/16)%2==0) 0xFFD08040.toInt() else 0xFF305080.toInt() },true)
    g.tex(2,S,IntArray(S*S){ val x=it%S; val y=it/S; val hgt=(128+60*sin(x*0.1)*sin(y*0.1)).toInt(); (hgt shl 24) or (0xFF shl 16) or ((x/2) shl 8) or (if(y>256)255 else 0) },false)
    g.tex(3,S,IntArray(S*S){ if((it%S/64)%4==0) 0xFFFFC040.toInt() else 0xFF000000.toInt() },true)
    g.tex(4,S,IntArray(S*S){ val x=it%S; val nx=(128+50*sin(x*0.2)).toInt(); 0xFF000000.toInt() or (nx shl 16) or (128 shl 8) or 240 },false)
    g.tex(5,S,IntArray(S*S){ val x=it%S; val y=it/S; ((y/4) shl 24) or ((x/2) shl 16) or (60 shl 8) or (y/2) },false)
    return g to listOf(a.toLong(),b.toLong()) }
  val (o,oi)=setup(false); val (nn,ni)=setup(true)
  val white=floatArrayOf(1f,0.8f,0.2f,0.7f)
  fun ln(x:Float,y:Float,z:Float)=floatArrayOf(x,y,z)+white
  val quad=listOf(-1f to -1f,1f to -1f,1f to 1f,-1f to -1f,1f to 1f,-1f to 1f)
  fun pt(x:Float,y:Float,z:Float)=quad.map{(a,b)->floatArrayOf(x,y,z,a,b)+white+floatArrayOf(9f)}.reduce(FloatArray::plus)
  val ov=Overlays5(ln(1.2f,0f,0f)+ln(1.8f,0f,0f)+ln(1.5f,1f,0f),quad.map{(a,b)->floatArrayOf(0f,a*1.5f,b*1.5f,1f,0f,0f,a,b,0.2f,0.6f,1f,0.4f)}.reduce(FloatArray::plus),ln(-2f,0.5f,0f)+ln(2f,0.5f,0f),pt(1f,1f,0f)+pt(0f,0f,-1.2f),ln(-2f,-1f,0f)+ln(2f,1f,0f),pt(0f,0f,-1.2f))
  val none=Overlays5(v=2)
  val full=Material(1,2,3,4,5)
  data class Case(val n:String,val f:Frame,val m:Material,val o:Overlays5=none,val sel:Boolean=false,val op:Float=1f,val which:Int=0)
  val cases= Shading.entries.map{Case("$it",frame(W,H,0.4f,y=0.8f,shading=it),full)} + Channel.entries.map{Case("$it",frame(W,H,0.4f,channel=it),full)} + listOf(
    Case("plain normal",frame(W,H,0.2f,channel=Channel.NORMAL),Material()),Case("plain cube normal",frame(W,H,0.5f,y=1.5f,channel=Channel.NORMAL),Material(),which=1),Case("mapped cube normal",frame(W,H,0.5f,y=1.5f,channel=Channel.NORMAL),full,which=1),Case("no material",frame(W,H,0.2f),Material()),Case("base only",frame(W,H,0.2f),Material(1)),Case("bloom",frame(W,H,0.4f,bloom=true),full),Case("selected",frame(W,H,0.4f),full,sel=true),Case("overlays",frame(W,H,0.4f,y=1f),full,ov),
    Case("half opaque",frame(W,H,0.4f),full,op=0.5f),Case("displaced",frame(W,H,0.4f,disp=0.08f),full,sel=true),Case("far",frame(W,H,0.4f,dist=20f),full),Case("cube",frame(W,H,0.5f,y=1.5f),full,which=1),Case("cube near",frame(W,H,0.5f,dist=1.3f),full,which=1),Case("udim",frame(W,H,0.4f),full.copy(columns=2,rows=2),which=1))
  for (c in cases) { val a=ByteArray(W*H*4); val b=ByteArray(W*H*4)
    o.render(c.f,listOf(MeshDraw(oi[c.which],listOf(c.m),c.sel,c.op)),c.o,a); nn.render(c.f,listOf(MeshDraw(ni[c.which],listOf(c.m),c.sel,c.op)),c.o,b)
    var mx=0; var sum=0L; var over=0; for(i in a.indices){ val d=abs((a[i].toInt() and 255)-(b[i].toInt() and 255)); mx=max(mx,d); sum+=d; if(d>2) over++ }
    println("${c.n.padEnd(14)} largest $mx  mean ${(sum*10000/a.size)/10000.0}  over 2: $over  lit ${a.count{it.toInt()!=0}}")
    if ("normal" in c.n || c.n=="NORMAL") for ((nm,p) in listOf("old" to a,"new" to b)) println("  $nm " + (1..5).joinToString("  "){ r-> (2..6).joinToString(" "){ q-> val i=(H*r/6*W+W*q/8)*4; listOf(p[i+2],p[i+1],p[i]).joinToString(""){ v-> (v.toInt() and 255).toString(16).padStart(2,'0') } } })
    for ((nm,p) in listOf("old" to a,"new" to b)) { val f=fopen("out/${c.n.replace(' ','_')}_$nm.bgra","wb"); p.usePinned{ fwrite(it.addressOf(0),1u,p.size.toULong(),f) }; fclose(f) } }
}
