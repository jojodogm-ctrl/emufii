package eu.emufii.app.ui.screens.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.LinearToneMapper
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Fence
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Renderer
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.SplashGate
import eu.emufii.app.ui.nav.Nav
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.ByteOrder
import eu.emufii.app.ui.nav.RightStick
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * The library's case models parsed and a row's worth of each put in reserve, under the launch screen. Done the first
 * time a console of cases showed, parsing its model and building its cases held the row empty for a tenth of a second.
 * Main thread, a frame given back between steps.
 */
internal suspend fun prewarmShelf(context: Context, roms: List<Rom>) {
    val app = context.applicationContext
    val counts = roms.asSequence().filterNot { it.console.usesShelfIcon }.groupingBy { shelfModel(it.console) }.eachCount()
    for ((name, count) in counts) {
        androidx.compose.runtime.withFrameNanos { }
        val model = ShelfEngine.model(app, name).await() ?: continue
        var made = 0
        val needed = min(SPARE_CASES, count + 1)
        while (model.instances < needed && ShelfEngine.stock(model)) {
            if (++made % 3 == 0) androidx.compose.runtime.withFrameNanos { }
        }
    }
}

internal val Console.usesShelfIcon: Boolean
    get() = when (this) {
        Console.PS1, Console.MASTER_SYSTEM, Console.MEGA_DRIVE, Console.GAME_GEAR, Console.SATURN,
        Console.DREAMCAST, Console.NEO_GEO, Console.FDS, Console.SEGA_CD, Console.SEGA_32X,
        Console.NGP, Console.NGPC, Console.NEO_GEO_CD, Console.ARCADE, Console.NAOMI, Console.ATOMISWAVE,
        Console.XBOX, Console.XBOX_360, Console.PS_VITA, Console.DOS, Console.SCUMMVM, Console.WINDOWS -> true
        else -> false
    }

internal fun shelfModel(console: Console): String = when (console) {
    Console.NES -> "nes"
    Console.SNES -> "snes"
    Console.N64 -> "n64"
    Console.GB -> "gb"
    Console.GBA -> "gba"
    Console.GAMECUBE -> "gamecube"
    Console.WII -> "wii"
    Console.WII_U -> "wiiu"
    Console.PSP -> "psp"
    Console.SWITCH -> "switch"
    Console.PS2 -> "ps2"
    Console.DS -> "ds"
    Console.THREE_DS -> "three_ds"
    Console.PS1, Console.SATURN, Console.DREAMCAST, Console.SEGA_CD, Console.NEO_GEO_CD -> "retail-jewel"
    Console.XBOX, Console.XBOX_360 -> "retail-keep"
    Console.PS3 -> "retail-bluray"
    Console.MASTER_SYSTEM, Console.MEGA_DRIVE, Console.SEGA_32X, Console.NEO_GEO, Console.GAME_GEAR -> "retail-clamshell"
    Console.GBC, Console.NGP, Console.NGPC, Console.FDS -> "retail-pocket"
    Console.PS_VITA -> "retail-portable"
    Console.ARCADE, Console.NAOMI, Console.ATOMISWAVE, Console.WINDOWS, Console.SCUMMVM, Console.DOS -> "retail-bigbox"
}

internal fun isCardboardCase(console: Console): Boolean = when (console) {
    Console.NES, Console.SNES, Console.N64, Console.GB, Console.GBA -> true
    else -> false
}

internal class ShelfItem(
    val key: String,
    val rom: Rom,
    val centerX: Float,
    val slotWidth: Float = 0f,
    val bottom: Float,
    val size: Float,
    val selected: Boolean,
    /** Under a finger: how near the case stands to where the held game rests, 1 there and 0 a slot away. */
    val focus: Float = if (selected) 1f else 0f,
    val follow: Boolean = false,
    /** The finger is on the row: its steps come as touch events do, unevenly. */
    val touched: Boolean = false,
    val hidden: Boolean = false,
    val lift: Float = 0f,
)

private class CaseModel(val asset: FilamentAsset, val center: FloatArray, val half: FloatArray, val shellColors: Map<String, ShellMaterial>) {
    val spare = ArrayDeque<CaseInstance>()
    var instances = 0
    val extent = 2f * max(half[0], half[1])
}

private class ShellMaterial(val factor: FloatArray, val tint: Boolean)

private class CaseInstance(instance: FilamentInstance, shellColors: Map<String, ShellMaterial>) {
    val entities = instance.entities
    val root = instance.root
    private val materials = instance.materialInstances
    private val fronts = materials.filter { it.name == "artwork_front" }
    private val backs = materials.filter { it.name == "artwork_back" }
    private val spines = materials.filter { it.name == "artwork_spine" }
    private val shell = materials.mapNotNull { material -> shellColors[material.name]?.let { material to it } }
    private var lastColor: Int? = null
    private var lastFront: Texture? = null
    private var lastBack: Texture? = null
    private var lastSpine: Texture? = null

    init {
        (fronts + backs + spines).forEach { it.setParameter("baseColorIndex", 0) }
        materials.filter { it.name == "frosted_exterior_edges" }.forEach { it.setDepthWrite(true) }
    }

    fun textures(front: Texture, back: Texture, spine: Texture, sampler: TextureSampler) {
        if (front !== lastFront) fronts.forEach { it.setParameter("baseColorMap", front, sampler) }
        if (back !== lastBack) backs.forEach { it.setParameter("baseColorMap", back, sampler) }
        if (spine !== lastSpine) spines.forEach { it.setParameter("baseColorMap", spine, sampler) }
        lastFront = front
        lastBack = back
        lastSpine = spine
    }

    fun boxColor(rgb: Int?): Boolean {
        if (shell.isEmpty() || rgb == lastColor) return false
        lastColor = rgb
        val color = rgb?.let { Color(it or 0xFF000000.toInt()).convert(ColorSpaces.LinearSrgb) }
        for ((material, shell) in shell) {
            val (red, green, blue, alpha) = shell.factor
            material.setParameter(
                "baseColorFactor",
                if (color == null) red else color.red * (if (shell.tint) red else 1f),
                if (color == null) green else color.green * (if (shell.tint) green else 1f),
                if (color == null) blue else color.blue * (if (shell.tint) blue else 1f),
                alpha,
            )
        }
        return true
    }
}

private class InkSheet(val material: Material, val face: Texture, val spine: Texture) {
    val motions = HashMap<String, ShelfPrintMotion>(3)
    var users = 0

    fun pause() {
        motions.values.forEach { it.pause() }
    }
}

private class CaseInk(private val engine: Engine, slot: Slot, val sheet: InkSheet, private val sampler: TextureSampler) {
    private class Surface(val material: MaterialInstance, val print: ShelfPrintFace)
    private class Binding(val renderable: Int, val primitive: Int, val original: MaterialInstance, val surface: Surface) {
        var active = true
    }
    private val bindings = mutableListOf<Binding>()
    private val surfaces = HashMap<String, Surface>(3)
    val frontReady get() = surfaces["artwork_front"]?.print?.usesInk == false
    val finished get() = surfaces.values.none { it.print.usesInk }

    init {
        sheet.users++
        val renderables = engine.renderableManager
        for (entity in slot.instance.entities) {
            val renderable = renderables.getInstance(entity)
            if (renderable == 0) continue
            for (primitive in 0 until renderables.getPrimitiveCount(renderable)) {
                val original = renderables.getMaterialInstanceAt(renderable, primitive)
                val name = original.name
                if (name != "artwork_front" && name != "artwork_back" && name != "artwork_spine") continue
                val surface = surfaces.getOrPut(name) {
                    val edge = name == "artwork_spine"
                    val insert = if (edge) sheet.spine else sheet.face
                    val motion = sheet.motions.getOrPut(name) { ShelfPrintMotion() }
                    val material = sheet.material.createInstance().apply {
                        setParameter("aspect", slot.model.half[if (edge) 2 else 0] / slot.model.half[1])
                        setParameter("insert", insert, sampler)
                        setParameter("cover", insert, sampler)
                        setParameter("phase", 0f)
                        setParameter("sweep", motion.sweep)
                    }
                    Surface(material, ShelfPrintFace(motion))
                }
                bindings += Binding(renderable, primitive, original, surface)
                renderables.setMaterialInstanceAt(renderable, primitive, surface.material)
            }
        }
    }

    private fun updateBindings() {
        for (binding in bindings) {
            val active = binding.surface.print.usesInk
            if (active == binding.active) continue
            val material = if (active) binding.surface.material else binding.original
            engine.renderableManager.setMaterialInstanceAt(binding.renderable, binding.primitive, material)
            binding.active = active
        }
    }

    fun cover(faces: Faces, animated: Boolean, firstPrint: Boolean) {
        fun bind(name: String, texture: Texture?, insert: Texture) {
            val surface = surfaces[name] ?: return
            surface.print.bind(texture != null, animated, firstPrint)
            surface.material.setParameter("cover", texture ?: insert, sampler)
            if (texture == null) surface.material.setParameter("phase", 0f)
        }
        bind("artwork_front", faces.front, sheet.face)
        bind("artwork_back", faces.back, sheet.face)
        bind("artwork_spine", faces.spine, sheet.spine)
        updateBindings()
    }

    fun moving(facesFront: Boolean) = surfaces["artwork_front"]?.print?.usesInk == true ||
        surfaces["artwork_spine"]?.print?.usesInk == true ||
        surfaces["artwork_back"]?.print?.moving(!facesFront) == true

    fun frame(now: Long) {
        var changed = false
        for (surface in surfaces.values) {
            val print = surface.print
            if (!print.usesInk) continue
            surface.material.setParameter("phase", print.frame(now))
            surface.material.setParameter("sweep", print.motion.sweep)
            if (!print.usesInk) changed = true
        }
        if (changed) updateBindings()
    }

    fun release() {
        val renderables = engine.renderableManager
        for (binding in bindings) {
            if (binding.active) renderables.setMaterialInstanceAt(binding.renderable, binding.primitive, binding.original)
        }
        surfaces.values.forEach { engine.destroyMaterialInstance(it.material) }
        if (--sheet.users == 0) {
            engine.destroyTexture(sheet.face)
            engine.destroyTexture(sheet.spine)
        }
    }
}

/** One engine for the process: the cases are parsed once, and each carousel borrows instances of them. */
private object ShelfEngine {
    private var engine: Engine? = null
    private lateinit var loader: AssetLoader
    private lateinit var resources: ResourceLoader
    private var inkMaterial: Deferred<Material>? = null
    private val loads = MainScope()
    private val models = HashMap<String, Deferred<CaseModel?>>()

    fun get(): Engine = engine ?: run {
        Filament.init()
        Gltfio.init()
        Engine.create().also { created ->
            engine = created
            loader = AssetLoader(created, UbershaderProvider(created), EntityManager.get())
            resources = ResourceLoader(created)
        }
    }

    fun model(context: Context, name: String): Deferred<CaseModel?> = models.getOrPut(name) {
        loads.async {
            val (buffer, colors) = withContext(Dispatchers.IO) {
                val bytes = runCatching { context.assets.open("physical-media/shelf/$name.glb").use { it.readBytes() } }
                    .getOrNull() ?: return@withContext null
                val shell = runCatching {
                    val json = JSONObject(context.assets.open("physical-media/shelf/$name.colors.json").bufferedReader().use { it.readText() })
                    json.keys().asSequence().associateWith { key ->
                        val material = json.getJSONObject(key)
                        val factor = material.getJSONArray("factor")
                        ShellMaterial(FloatArray(4) { factor.getDouble(it).toFloat() }, material.optBoolean("tint"))
                    }
                }.getOrDefault(emptyMap())
                ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { flip() } to shell
            } ?: return@async null
            val engine = get()
            val first = arrayOfNulls<FilamentInstance>(1)
            val asset = loader.createInstancedAsset(buffer, first) ?: return@async null
            resources.loadResources(asset)
            val box = asset.boundingBox
            CaseModel(asset, box.center.copyOf(), box.halfExtent.copyOf(), colors).also { model ->
                first.filterNotNull().forEach { model.spare += CaseInstance(it, colors) }
                model.instances = model.spare.size
            }
        }
    }

    fun borrow(model: CaseModel): CaseInstance? = model.spare.removeFirstOrNull() ?: loadInstance(model)

    fun ink(context: Context): Deferred<Material> = inkMaterial ?: loads.async {
        val bytes = withContext(Dispatchers.IO) { context.assets.open("shelf-ink.filamat").use { it.readBytes() } }
        Material.Builder().payload(ByteBuffer.wrap(bytes), bytes.size).build(get())
    }.also { inkMaterial = it }

    /** One more case of [model] put in reserve; false when the loader has none to give. */
    fun stock(model: CaseModel): Boolean = loadInstance(model)?.also { model.spare += it } != null

    private fun loadInstance(model: CaseModel): CaseInstance? = loader.createInstance(model.asset)?.let {
        model.instances++
        CaseInstance(it, model.shellColors)
    }

    /** What a case in reserve shows: the textures of the carousel that lent it may be gone by the time it is lent again. */
    val blank: Texture by lazy {
        val engine = get()
        Texture.Builder().width(1).height(1).levels(1).sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8).build(engine).also {
            TextureHelper.setBitmap(engine, it, 0, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) })
        }
    }
}

private class Faces(val front: Texture?, frontBytes: Long, cut: Bitmap?, val jacket: ShelfPrint?, val preview: Boolean = false) {
    val cut = WeakReference(cut)
    var spineCut: WeakReference<Bitmap>? = null
        private set
    var back: Texture? = null
        private set
    var spine: Texture? = null
        private set
    var bytes = frontBytes
        private set
    var print: ShelfPrint? = null
        private set
    var complete = false
        private set
    private var references = 1
    private var spineBytes = 0L

    fun setSpine(texture: Texture, image: Bitmap, size: Long) {
        check(!complete && references == 1)
        spine = texture
        spineCut = WeakReference(image)
        bytes += size - spineBytes
        spineBytes = size
    }

    fun finish(back: Texture?, detailBytes: Long, print: ShelfPrint?) {
        check(!complete && references == 1)
        this.back = back
        bytes += detailBytes
        this.print = print
        complete = true
    }

    fun retain(): Faces {
        references++
        return this
    }

    fun release(engine: Engine) {
        if (--references != 0) return
        front?.let(engine::destroyTexture)
        back?.let(engine::destroyTexture)
        spine?.let(engine::destroyTexture)
    }
}

private class Slot(val key: String, val rom: Rom, val model: CaseModel, val instance: CaseInstance) {
    val pose = FloatArray(16)
    var grow = 1f
    var growVelocity = 0f
    var roll = 0f
    var rollVelocity = 0f
    var yaw = REST_YAW
    var yawVelocity = 0f
    val turn = ShelfTurn()
    var lastX = Float.NaN
    var lastSize = Float.NaN
    var lastBottom = Float.NaN
    var cover: Faces? = null
    var inkJob: Job? = null
    var ink: CaseInk? = null
    var firstPrint = false
    var playingInk = false
    var showing = true
    var inScene = false
    var layoutPass = 0L
}

/**
 * The carousel's cases, drawn by Filament on a transparent [TextureView] behind the row. The row stays the layout,
 * the touch and the cursor; each frame reads where its items are and stands a case on each, leaning against its
 * own speed and against the cursor flying over it, on underdamped springs so a case sways once as it settles.
 */
internal class ShelfStage(private val context: Context, val animated: Boolean) {
    private val engine = ShelfEngine.get()
    private val transforms = engine.transformManager
    private val renderer: Renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val cameraEntity = EntityManager.get().create()
    private val camera: Camera = engine.createCamera(cameraEntity)
    private val view: View = engine.createView()
    private val sun = EntityManager.get().create()
    private val light: IndirectLight
    private val ui = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var textureHost: WeakReference<TextureView>? = null
    var overscan = 0
    private val textureMotion = ShelfTextureMotion()
    private val textureMatrix = android.graphics.Matrix()
    private var textureOffset = 0f
    private val srgb = SwapChain.isSRGBSwapChainSupported(engine)
    private val colorGrading = if (srgb) null else ColorGrading.Builder().toneMapper(LinearToneMapper()).build(engine)
    private var swapChain: SwapChain? = null
    private var width = 0
    private var height = 0
    private val slots = HashMap<String, Slot>()
    private val inkSlots = ArrayList<Slot>()
    private val modelScope = MainScope()
    private val models = HashMap<String, CaseModel?>()
    private var layoutPass = 0L
    private val covers = LinkedHashMap<String, Faces>(32, 0.75f, true)
    val artworkStore by lazy { ArtworkStore(context) }
    private var coverBytes = 0L
    private val awaitingLatch = mutableMapOf<String, Long>()
    private val presented = mutableStateMapOf<String, Unit>()
    private val ink by lazy { ShelfInk(context) }
    private val sampler = TextureSampler(TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE).apply { anisotropy = 8f }
    private val matrix = FloatArray(16)
    private var lastNanos = 0L
    private var cursorX = Float.NaN
    private var cursorVelocity = 0f

    private val rowLead = ShelfRowLead(animated)
    private var dirty = true
        set(value) {
            field = value
            if (value) {
                settledFrame = 0L
                wake()
            }
        }
    /** The last image drawn for a change in the row; 0 until one shows the cases as they stand. */
    private var settledFrame = 0L
    private var lagTicks = 0

    /** The image the view holds, by its number. A surface's first one can come out with the clock's time instead: it counts for none. */
    private val shownFrame get() = textureHost?.get()?.surfaceTexture?.timestamp?.takeIf { it <= drawn } ?: 0L

    /** Two images queued while the GPU is late leave the view on the first, until a third comes. */
    private val lagging get() = settledFrame != 0L && lagTicks < MAX_LAG_TICKS && shownFrame < settledFrame
    private var running = false
    private var released = false

    var items: () -> List<ShelfItem> = { emptyList() }
        set(value) {
            if (field === value) return
            field = value
            wake()
        }
    /** Under a finger, where the held game will rest, in the row's pixels; null leaves the cursor on the selection. */
    var cursorAt: () -> Float? = { null }
        set(value) {
            if (field === value) return
            field = value
            wake()
        }
    /** Where the selection stands when it is no case, in the row's pixels: the cursor goes to it as it does to one. */
    var medalAt: () -> Float? = { null }
        set(value) {
            if (field === value) return
            field = value
            wake()
        }
    var dragX: () -> Float = { Float.NaN }

    var lifting = false

    /** False while something else shows this stage's case: the right stick then leaves it where it stands. */
    var steered = true

    private var eye = FloatArray(3)
    private var eyeSet = false

    /** The camera stands in front of the selected case rather than the middle of the view. */
    var eyeOnCursor = false

    /** How much farther back than usual the camera stands; the cases keep their size on screen. */
    var depth = 1f
        set(value) {
            if (field == value) return
            field = value
            frameCamera()
            dirty = true
        }

    /**
     * Looks from [x], [y] (view pixels) at [viewHeight]'s usual distance instead of from the middle of this view:
     * the zoom sees its case exactly as the row's own view does, so the two hand it over without a jump.
     */
    fun lookFrom(x: Float, y: Float, viewHeight: Float) {
        val d = viewHeight * CAMERA_DISTANCE
        if (eyeSet && eye[0] == x && eye[1] == y && eye[2] == d) return
        eye[0] = x; eye[1] = y; eye[2] = d
        eyeSet = true
        aim()
        dirty = true
    }

    /** Black over what lies under the view, 0 to 1: drawn by the view itself, a TextureView under it still shows through a scrim of Compose's. */
    var backdrop = 0f
        set(value) {
            if (field == value) return
            if ((field == 0f) != (value == 0f)) {
                view.blendMode = if (value == 0f) View.BlendMode.OPAQUE else View.BlendMode.TRANSLUCENT
            }
            field = value
            renderer.clearOptions = renderer.clearOptions.apply { clearColor = doubleArrayOf(0.0, 0.0, 0.0, value.toDouble()) }
            dirty = true
        }

    init {
        view.scene = scene
        view.camera = camera
        // The swap chain keeps alpha. The shelf is the only view in it, so it can replace the clear buffer.
        view.blendMode = View.BlendMode.OPAQUE
        view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply { enabled = true; sampleCount = 4 }
        view.antiAliasing = View.AntiAliasing.NONE
        view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply { enabled = false }
        view.setShadowingEnabled(false)
        // Post-processing is a full-screen pass out of the budget both screens share; an sRGB swap chain takes over its one job here.
        view.isPostProcessingEnabled = !srgb
        colorGrading?.let { view.colorGrading = it }
        renderer.clearOptions = renderer.clearOptions.apply { clear = true; clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0) }
        camera.setExposure(16f, 1f / 125f, 100f)
        light = IndirectLight.Builder()
            .irradiance(3, floatArrayOf(
                0.92f, 0.95f, 1.00f,
                0.10f, 0.12f, 0.16f,
                0.20f, 0.22f, 0.26f,
                -0.04f, -0.03f, -0.02f,
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
            ))
            .intensity(LIGHT_SKY)
            .build(engine)
        scene.indirectLight = light
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1f, 0.96f, 0.9f)
            .intensity(LIGHT_SUN)
            .direction(0.45f, -0.6f, -0.65f)
            .castShadows(false)
            .build(engine, sun)
        scene.addEntity(sun)
        ui.isOpaque = false
        ui.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                presented.clear()
                for (slot in slots.values) if (slot.inScene) awaitingLatch[slot.key] = drawn
                resetFrameTiming()
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface, ui.swapChainFlags or (if (srgb) SwapChain.CONFIG_SRGB_COLORSPACE else 0L))
                dirty = true
            }

            override fun onDetachedFromSurface() {
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                }
                swapChain = null
                settledFrame = 0L
                pausePrints()
            }

            override fun onResized(width: Int, height: Int) {
                this@ShelfStage.width = (width - 2 * overscan).coerceAtLeast(0)
                this@ShelfStage.height = height
                view.viewport = Viewport(0, 0, width, height)
                frameCamera()
                dirty = true
                // A still row was not drawn again: a resized window stretched its last image to the new view.
                wake()
            }
        }
    }

    fun attach(texture: TextureView) {
        textureHost = WeakReference(texture)
        textureOffset = 0f
        ui.attachTo(texture)
        start()
    }

    fun start() {
        if (running || released) return
        resetFrameTiming()
        running = true
        reads.start()
        RightStick.listeners += stick
        for (slot in slots.values) if (slot.showing) prepareInk(slot)
        wake()
    }

    fun stop() {
        running = false
        for (slot in slots.values) slot.inkJob?.cancel()
        pausePrints()
        ticking = false
        reads.stop()
        reads.clear()
        RightStick.listeners -= stick
        Choreographer.getInstance().removeFrameCallback(tick)
        renderQueue.removeCallbacks(render)
    }

    fun wake() {
        if (!running || ticking) return
        ticking = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(tick)
    }

    private var ticking = false
    private val stick: () -> Unit = { main.post { wake() } }
    private val reads = androidx.compose.runtime.snapshots.SnapshotStateObserver { main.post(it) }
    private val changed: (ShelfStage) -> Unit = { it.wake() }

    private fun prepareFront(slot: Slot) {
        val key = slot.key
        if (hasFront(key)) return
        adopt(slot.rom)
        if (needsFront(key)) nearbySleeves[key]?.let { showSleeve(key, it) }
        requests.visible(key, needsFront(key))
        if (key in covers || slot.firstPrint) return
        ShelfFaces.previewFor(slot.rom, artworkStore.chosenFor(slot.rom))?.let { image ->
            install(key, Faces(engine.upload(image), image.textureBytes(), image, null, preview = true))
        }
    }

    suspend fun cutSleeve(
        rom: Rom,
        scans: Map<String, Bitmap>,
        sources: Map<String, Any>,
        jacket: ShelfSleeve?,
        print: ShelfPrint?,
        jacketOnly: Boolean = false,
        whole: Boolean = false,
    ): ShelfSleeve = withContext(eu.emufii.app.ImageWork) {
        val model = shelfModel(rom.console)
        val aspect = FACE_ASPECT.getValue(model)
        val front = jacket?.front ?: scans["front"]?.let {
            editionFace(faceBitmap(it, aspect, whole, contain = model in retailDimensions), rom.emufiiEdition)
        }
        val back = scans["back"]?.let { faceBitmap(it, aspect, false, contain = model in retailDimensions) } ?: jacket?.faces?.get("back")
        val spine = scans["spine"]?.let { source ->
            val bitmap = soft(source)
            try { fitSpine(model, bitmap) } finally { if (bitmap !== source) bitmap.recycle() }
        } ?: jacket?.takeIf { it.hasPrintedSpine }?.faces?.get("spine")
        val parts = scans["full"]?.let { wrap ->
            PhysicalMediaArtwork.withSleeveCrop(wrap, sources["full"]) {
                cutWrap(model, it, front == null, back == null, spine == null)
            }
        }
        val cover = front ?: parts?.first?.let { editionFace(it, rom.emufiiEdition) }
        ShelfSleeve(
            listOfNotNull(
                cover?.let { "front" to it },
                (back ?: parts?.second)?.let { "back" to it },
                (spine ?: parts?.third)?.let { "spine" to it },
            ).toMap(),
            jacket?.sources.orEmpty() + sources, print, jacketOnly,
            preview = jacket?.preview ?: cover?.let {
                Bitmap.createScaledBitmap(it, (aspect * PREVIEW_PX).roundToInt(), PREVIEW_PX, true)
            },
            choice = print?.choice ?: jacket?.choice,
            spineChoice = print?.spine ?: jacket?.spineChoice,
        ).withSpine(context, rom, jacket, artworkStore.spineFor(rom))
    }

    private fun fitSpine(model: String, image: Bitmap): Bitmap {
        val length = max(image.width, image.height)
        val h = min(length, FACE_PX)
        val w = spineWidth(model, h)
        val scale = h.toFloat() / length
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { out ->
            val transform = android.graphics.Matrix().apply {
                setTranslate(-image.width / 2f, -image.height / 2f)
                if (image.width > image.height) postRotate(90f)
                postScale(scale, scale)
                postTranslate(w / 2f, h / 2f)
            }
            Canvas(out).drawPaint(Paint(Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(transform) }
            })
        }
    }

    private fun cutWrap(
        model: String,
        wrap: Bitmap,
        includeFront: Boolean,
        includeBack: Boolean,
        includeSpine: Boolean,
    ): Triple<Bitmap?, Bitmap?, Bitmap?> {
        val w = wrap.width
        val spineW = (w * wrapSpineShare(model, w, wrap.height)).roundToInt().coerceAtLeast(1)
        val side = (w - spineW) / 2
        val soft = soft(wrap)
        val aspect = FACE_ASPECT.getValue(model)
        fun face(left: Int, right: Int): Bitmap {
            val crop = Bitmap.createBitmap(soft, left, 0, right - left, soft.height)
            return try {
                faceBitmap(crop, aspect, false)
            } finally {
                if (crop !== soft) crop.recycle()
            }
        }
        try {
            val front = if (includeFront) face(side + spineW, w) else null
            val back = if (includeBack) face(0, side) else null
            val spine = if (includeSpine) {
                val strip = Bitmap.createBitmap(soft, side, 0, spineW, soft.height)
                try { fitSpine(model, strip) } finally { if (strip !== soft) strip.recycle() }
            } else null
            return Triple(front, back, spine)
        } finally {
            if (soft !== wrap) soft.recycle()
        }
    }

    private val pending = LinkedHashMap<String, SleeveUpload>()
    private class CoverFeed(jacket: ShelfPrint?) {
        var users = 0
        var checkedLocal = false
        val jacket = mutableStateOf(jacket)
    }
    private val feeds = HashMap<String, CoverFeed>()
    private val nearbySleeves = mutableStateMapOf<String, ShelfSleeve>()
    val requests = ShelfCoverRequests()

    fun attachCoverFeed(key: String) {
        feeds.getOrPut(key) { CoverFeed(covers[key]?.jacket) }.users++
    }

    fun detachCoverFeed(key: String) {
        val feed = feeds[key] ?: return
        if (--feed.users > 0) return
        feeds.remove(key)
        nearbySleeves.remove(key)
        requests.detach(key)
        dropUpload(key)
    }

    private fun dropUpload(key: String) {
        pending.remove(key)?.discard()
    }

    private fun hasFront(key: String) = covers[key]?.let { !it.preview && it.front != null } == true

    fun needsFront(key: String): Boolean = !hasFront(key) && key !in pending

    fun localCoversChecked(key: String, checked: Boolean) {
        feeds[key]?.checkedLocal = checked
    }

    fun prepareRise(key: String): Boolean {
        if (!hasFront(key)) {
            if (key !in pending) return feeds[key]?.checkedLocal == true
            // The Compose case can already draw the queued sleeve if the surface is unavailable.
            if (running && ui.isReadyToRender && swapChain != null) return false
        }
        SplashGate.firstPrints.finish(key)
        val slot = slots[key]
        val cover = slot?.cover
        if (slot != null && cover != null && (slot.firstPrint || slot.ink?.frontReady == false)) {
            slot.firstPrint = false
            paint(slot, cover, reveal = false)
            dirty = true
        }
        return true
    }

    fun hasJacket(key: String, print: ShelfPrint): Boolean = feeds[key]?.jacket?.value == print

    fun showSleeve(key: String, sleeve: ShelfSleeve) {
        if (released) return
        val queued = pending[key]
        if (queued?.sleeve === sleeve || sleeve.print != null && hasPrint(key, sleeve.print)) return
        if (key in feeds) nearbySleeves[key] = sleeve
        ShelfFaces.keep(key, sleeve)
        if (queued == null) pending[key] = SleeveUpload(key, sleeve) else queued.replace(sleeve)
        wake()
    }

    var presence: () -> Float = { 1f }
    var holdFrameWhileHidden = false
        set(value) {
            if (field == value) return
            field = value
            dirty = true
        }
    var scrolling: () -> Boolean = { false }
    private var scrollingNow = false
    private var selectedKey: String? = null

    private inner class SleeveUpload(val key: String, initial: ShelfSleeve) {
        var sleeve = initial
            private set
        private var preparedSpine: Texture? = null
        private val spineImage get() = sleeve.faces["spine"]
        private fun installedFront(): Faces? = covers[key]?.takeIf {
            !it.preview && !it.complete && (it.front == null) == (sleeve.front == null) && it.cut.get() === sleeve.front
        }
        val needsFront get() = installedFront()?.let { spineImage != null && it.spineCut?.get() !== spineImage } ?: true

        fun replace(next: ShelfSleeve) {
            if (spineImage !== next.faces["spine"]) discard()
            sleeve = next
        }

        fun discard() {
            preparedSpine?.let(engine::destroyTexture)
            preparedSpine = null
        }

        fun step(): Boolean {
            val previous = installedFront()
            val spine = spineImage
            // Bind the front and spine together, but send only one bitmap per frame.
            if (previous == null && spine != null && preparedSpine == null) {
                preparedSpine = engine.upload(spine)
                return false
            }
            val front = sleeve.front
            val faces = previous ?: Faces(front?.let(engine::upload), front?.textureBytes() ?: 0L, front, sleeve.print)
            val newSpine = spine != null && faces.spineCut?.get() !== spine
            val oldSpine = faces.spine
            if (spine != null && newSpine) {
                val before = faces.bytes
                faces.setSpine(preparedSpine ?: engine.upload(spine), spine, spine.textureBytes())
                preparedSpine = null
                if (previous != null) coverBytes += faces.bytes - before
            }
            if (previous == null) install(key, faces) else if (newSpine) {
                paintCover(key, faces)
                oldSpine?.let(engine::destroyTexture)
                trimCovers(key)
            }
            if (sleeve.jacketOnly) return true
            val back = sleeve.faces["back"]
            if (back != null && (previous == null || newSpine)) return false
            val bytes = back?.textureBytes() ?: 0L
            faces.finish(back?.let(engine::upload), bytes, sleeve.print)
            coverBytes += bytes
            if (back != null) paintCover(key, faces)
            trimCovers(key)
            return true
        }
    }

    fun hasPrint(key: String, print: ShelfPrint): Boolean {
        val queued = pending[key]
        return if (queued != null) !queued.sleeve.jacketOnly && queued.sleeve.print == print else covers[key]?.print == print
    }

    fun hasCover(key: String) = covers[key]?.complete == true

    fun refreshBoxColor(rom: Rom) {
        val slot = slots[rom.libraryKey] ?: return
        if (slot.instance.boxColor(artworkStore.shellColors(rom).box)) wake()
    }

    fun adopt(rom: Rom) {
        val key = rom.libraryKey
        if (hasCover(key) || pending.containsKey(key)) return
        val row = CaseZoom.row
        if (row != null && row !== this && row.hasCover(key)) {
            row.covers[key]?.let {
                install(key, it.retain())
                return
            }
        }
        ShelfFaces.sleeveFor(key)?.takeIf {
            it.print?.choice == artworkStore.chosenFor(rom) && it.print?.spine == artworkStore.spineFor(rom)
        }?.let { showSleeve(key, it) }
    }

    private fun install(key: String, faces: Faces) {
        if (released) {
            faces.release(engine)
            return
        }
        val old = covers.put(key, faces)
        feeds[key]?.jacket?.value = faces.jacket
        coverBytes += faces.bytes - (old?.bytes ?: 0L)
        paintCover(key, faces)
        old?.release(engine)
        trimCovers(key)
    }

    private fun paintCover(key: String, faces: Faces) {
        slots[key]?.let {
            paint(it, faces)
            if (it.showing) dirty = true
        }
    }

    private fun soft(bitmap: Bitmap): Bitmap = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap

    fun release() {
        if (released) return
        modelScope.cancel()
        pending.values.forEach { it.discard() }
        pending.clear()
        stop()
        released = true
        slots.values.forEach { free(it) }
        slots.clear()
        ui.detach()
        covers.values.forEach { it.release(engine) }
        covers.clear()
        coverBytes = 0L
        feeds.clear()
        nearbySleeves.clear()
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        colorGrading?.let(engine::destroyColorGrading)
        engine.destroyScene(scene)
        engine.destroyIndirectLight(light)
        engine.destroyEntity(sun)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(sun)
        EntityManager.get().destroy(cameraEntity)
    }

    private val main = Handler(Looper.getMainLooper())
    private val renderQueue = Handler.createAsync(Looper.getMainLooper())
    private var frameNanos = 0L
    private var lastTick = 0L
    private var frameIntervalNanos = 16_666_667L

    /** Frames in a row that left no time for an upload: a device late on every one would never print its cases. */
    private var lateFrames = 0

    private fun resetFrameTiming() {
        lastTick = 0L
        textureMotion.reset()
        updateTextureOffset()
        lastNanos = 0L
        cursorX = Float.NaN
        cursorVelocity = 0f
        for (slot in slots.values) slot.lastX = Float.NaN
    }

    fun setRefreshRate(hz: Float) {
        if (hz > 0f && hz.isFinite()) frameIntervalNanos = (1_000_000_000.0 / hz).roundToLong()
    }

    private fun updateTextureOffset() {
        val offset = textureMotion.offset(overscan)
        if (offset == textureOffset) return
        textureOffset = offset
        textureMatrix.setTranslate(offset, 0f)
        textureHost?.get()?.setTransform(textureMatrix)
    }

    private val tick: Choreographer.FrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            if (!running || !ticking) return
            // Now and then the system calls a second frame a few milliseconds after one, inside the same refresh:
            // drawn again there, the image just made was replaced before the view had shown it, and the cases stood
            // still for a frame and covered two the next. That second call is left out.
            val since = nanos - lastTick
            if (lastTick != 0L && since < frameIntervalNanos / 2) {
                Choreographer.getInstance().postFrameCallback(this)
                return
            }
            lastTick = nanos
            frameNanos = nanos
            textureHost?.get()?.invalidate()
            // Let layout and any queued texture notifications run before submitting the next buffer.
            renderQueue.post(render)
        }
    }

    private val render: Runnable = Runnable {
        if (!running) return@Runnable
        val nanos = frameNanos
        val before = lastNanos
        val elapsed = if (before == 0L) frameIntervalNanos else nanos - before
        val dt = (elapsed / 1e9f).coerceIn(1f / 240f, 1f / 30f)
        lastNanos = nanos
        val moving = step(dt)
        if (rowLead.stale) {
            // The image already shown stays; the next frame measures the row's step over both.
            lastNanos = before
            Choreographer.getInstance().postFrameCallback(tick)
            return@Runnable
        }
        val ready = ui.isReadyToRender && swapChain != null && width != 0
        val rowPresence = presence()
        val holdFrame = holdFrameWhileHidden && rowPresence == 0f
        val upload = if (ready && pending.isNotEmpty()) {
            nextShelfUpload(pending.values, !scrollingNow && (rowPresence == 0f || rowPresence == 1f),
                { it.needsFront }, { slots[it.key]?.showing == true }, { it.key == selectedKey })
        } else null
        val deadline = nanos + frameIntervalNanos - UI_SLACK_NS
        val uploadBudget = if (upload != null) minOf(frameIntervalNanos / 3, UPLOAD_SLACK_NS) else 0L
        // A motion-free switch keeps the outgoing surface buffer until the replacement row is ready.
        val push = !moving && !dirty && lagging && ++lagTicks % PUSH_TICKS == 0
        if (!holdFrame && (moving || dirty || push)) draw(nanos, deadline - uploadBudget, again = push)
        // Under the loading screen no motion can stutter: the covers go up as fast as they are read.
        val unseen = SplashGate.pending
        if (upload != null && (holdFrame || unseen || !dirty)) {
            val late = !unseen && rowPresence != 0f && deadline - System.nanoTime() < uploadBudget
            lateFrames = if (late) lateFrames + 1 else 0
            if (!late || !scrollingNow && lateFrames >= LATE_FRAMES) {
                lateFrames = 0
                if (upload.step()) dropUpload(upload.key)
            }
        }
        // Still, it waits for a wake: ticking on, every vsync read the row and woke the main thread, in the background too.
        if (moving || ready && ((!holdFrame && (dirty || lagging)) || upload != null)) Choreographer.getInstance().postFrameCallback(tick)
        else ticking = false
    }

    private fun draw(nanos: Long, handoverUntil: Long, again: Boolean) {
        val chain = swapChain ?: return
        if (!ui.isReadyToRender || width == 0) return
        if (!renderer.beginFrame(chain, nanos)) {
            dirty = true
        } else {
            // Numbers the image, for the view to tell which one it holds.
            renderer.setPresentationTime(drawn + 1)
            for (i in inkSlots.indices.reversed()) {
                val slot = inkSlots[i]
                val ink = slot.ink ?: continue
                if (!slot.playingInk) continue
                ink.frame(nanos)
                finishPrint(slot, ink)
            }
            renderer.render(view)
            renderer.endFrame()
            textureMotion.submit()
            // Held here, in the frame's own spare time, until the image is handed to the view: left to arrive when
            // it would, it sometimes came after the next frame was drawn, and the cases stood still for that frame
            // and covered two the next, while the row and the cursor over them had moved on time. A fence, which
            // waits for the hand-over alone: flushAndWait also waits for the GPU to finish drawing, 10 ms and more
            // of the main thread on a row of 3DS cases.
            val budget = (handoverUntil - System.nanoTime()).coerceIn(0L, HANDOVER_WAIT_NS)
            if (budget > 0L) {
                val fence = engine.createFence()
                fence.wait(Fence.Mode.FLUSH, budget)
                engine.destroyFence(fence)
            }
            dirty = false
            drawn++
            if (!again && slots.values.any { it.inScene }) {
                settledFrame = drawn
                lagTicks = 0
            }
        }
    }

    /** Frames rendered, and frames the view latched into its window: a hand-over waits for the second to pass the first. */
    var drawn = 0L
        private set
    var latched = 0L
        private set

    fun latch() {
        // TextureView applies its transform immediately after notifying us of the new buffer.
        textureMotion.latch()
        updateTextureOffset()
        latched++
        if (awaitingLatch.isNotEmpty()) awaitingLatch.entries.removeAll { (key, before) ->
            if (drawn <= before) false else {
                presented[key] = Unit
                true
            }
        }
    }

    private fun pausePrints() {
        for (slot in inkSlots) {
            if (slot.playingInk) slot.ink?.sheet?.pause()
            slot.playingInk = false
        }
    }

    private var iconsOnly = false

    /** The view holds the row as it stands, no cover on its way to it. */
    fun readyToReveal(): Boolean = iconsOnly || settledFrame != 0L && shownFrame >= settledFrame &&
        slots.values.none { it.showing && (!it.inScene || awaitsFront(it.key)) }

    private fun awaitsFront(key: String) = !hasFront(key) && (key in pending || feeds[key]?.checkedLocal == false)

    fun hasPresented(key: String) = key in presented

    fun drawWaitingCase(canvas: Canvas, rom: Rom, width: Float, height: Float) {
        val key = rom.libraryKey
        if (hasPresented(key) || CaseZoom.key == key || holdFrameWhileHidden && presence() == 0f) return
        val front = if (animated && SplashGate.firstPrints.pending(key)) null else {
            covers[key]?.cut?.get() ?: nearbySleeves[key]?.front ?: ShelfFaces.previewFor(rom, artworkStore.chosenFor(rom))
        }
        ink.waitingCase(canvas, rom.console, width, height, front)
    }

    /** Places every case for this frame; true while anything still moves. */
    private fun step(dt: Float): Boolean {
        if (width == 0) return false
        var list: List<ShelfItem> = emptyList()
        var held: Float? = null
        var medal: Float? = null
        var veiled = false
        reads.observeReads(this, changed) {
            list = items()
            held = cursorAt()
            medal = medalAt()
            scrollingNow = scrolling()
            veiled = inkSlots.isNotEmpty() && (Nav.veiled || SplashGate.visible)
        }
        layoutPass++
        var probe = Float.NaN
        var touched = false
        var target: ShelfItem? = null
        iconsOnly = list.isNotEmpty()
        for (item in list) {
            if (target == null && item.selected) target = item
            if (item.touched) touched = true
            if (item.rom.console.usesShelfIcon) continue
            iconsOnly = false
            val slot = slots[item.key] ?: continue
            slot.layoutPass = layoutPass
            if (probe.isNaN()) probe = item.centerX - slot.lastX
        }
        val previousLead = rowLead.shift
        var moving = rowLead.update(probe, touched, if (touched && animated) dragX() else Float.NaN, dt, frameIntervalNanos / 1e9f)
        if (rowLead.stale) return true
        if (overscan > 0) {
            textureMotion.advance(probe, rowLead.shift - previousLead)
            updateTextureOffset()
        }
        selectedKey = target?.key
        if (iconsOnly && slots.isEmpty()) {
            cursorX = held ?: target?.centerX ?: Float.NaN
            cursorVelocity = 0f
            return false
        }

        val aim = held
        val goal = target?.centerX ?: medal
        if (aim != null) {
            // Under a finger the cursor stands where the held game will rest: chasing each new selection, it sprang a
            // slot at every game passing the middle, leaning the cases round it and, on one screen, moving the camera.
            cursorX = aim
            cursorVelocity = 0f
        } else if (goal != null) {
            if (cursorX.isNaN() || !animated) {
                cursorX = goal
                cursorVelocity = 0f
            } else {
                // Critically damped, the cursor's own glide: what the cases feel passing over them.
                val k = CURSOR_STIFFNESS
                val a = k * (goal - cursorX) - 2f * sqrt(k) * cursorVelocity
                cursorVelocity += a * dt
                cursorX += cursorVelocity * dt
                if (abs(goal - cursorX) > 0.5f || abs(cursorVelocity) > 1f) moving = true
            }
        }

        if (eyeOnCursor && !eyeSet && !cursorX.isNaN() && abs(eye[0] - cursorX) > 0.01f) {
            eye[0] = cursorX
            aim()
            moving = true
        }
        if (eyeOnCursor) CaseZoom.rowEye = eye[0]

        val existing = slots.values.iterator()
        var removed = false
        while (existing.hasNext()) {
            val slot = existing.next()
            if (slot.layoutPass == layoutPass) continue
            existing.remove()
            free(slot)
            if (slot.key !in feeds) dropUpload(slot.key)
            removed = true
            moving = true
        }
        if (removed) {
            dirty = true
            trimCovers()
        }
        for (item in list) {
            if (item.rom.console.usesShelfIcon) continue
            val name = shelfModel(item.rom.console)
            val slot = slots[item.key] ?: create(item, name) ?: continue
            val showing = !item.hidden
            if (slot.showing != showing) {
                slot.showing = showing
                updateVisibility(slot)
                if (showing) prepareInk(slot) else slot.inkJob?.cancel()
                moving = true
            }
            moving = place(slot, item, dt) or moving
            if (showing && item.selected && slot.ink == null && slot.cover?.back == null) prepareInk(slot)
            slot.ink?.let { ink ->
                val play = animated && showing && !veiled && item.size >= 4f && swapChain != null && ink.moving(slot.turn.facesFront)
                if (slot.playingInk && !play) ink.sheet.pause()
                slot.playingInk = play
                if (play) moving = true
            }
        }
        if (!lifting && target != null && !target.hidden) slots[target.key]?.let { hand(it) }
        return moving
    }

    private fun place(slot: Slot, item: ShelfItem, dt: Float): Boolean {
        val placed = !slot.lastX.isNaN()
        // A case growing in place moves no centre: its size and foot count as a move too, or it is never redrawn.
        val shifted = !placed || abs(item.centerX - slot.lastX) > 0.01f ||
            item.size != slot.lastSize || item.bottom != slot.lastBottom
        slot.lastX = item.centerX
        slot.lastSize = item.size
        slot.lastBottom = item.bottom

        // Only the cases under the cursor lean: every case scrolls at the row's speed, so leaning on it tilted the whole row as one.
        val near = if (cursorX.isNaN() || item.size <= 0f) 0f else {
            val distance = (item.centerX - cursorX) / (item.size * LEAN_REACH)
            exp(-distance * distance)
        }
        val speed = (rowLead.velocity + cursorVelocity * CURSOR_SHARE) * near
        val push = if (animated) sign(speed) * (abs(speed) - STILL_SPEED).coerceAtLeast(0f) else 0f
        val rollTarget = (push * ROLL_PER_SPEED).coerceIn(-MAX_ROLL, MAX_ROLL)
        // Off-centre, the row runs far past the camera on one side: each case is turned back by the angle the camera
        // sees it from, so every one shows the same turn as the case in front of it, the far right ones included.
        val sight = if (eyeOnCursor && !eyeSet && eye[2] > 0f) atan((item.centerX - eye[0]) / eye[2]) else 0f
        val turn = (REST_YAW + (SELECTED_YAW - REST_YAW) * item.focus) * (1f - item.lift)
        val yawTarget = turn - sight - (push * YAW_PER_SPEED).coerceIn(-MAX_YAW, MAX_YAW)
        val growTarget = 1f + (GROW - 1f) * item.focus
        val steering = item.selected && steered
        val ownsTurn = if (lifting) CaseZoom.key == item.key else !item.selected || !CaseZoom.up
        val spinning = !item.hidden && ownsTurn && slot.turn.step(
            dt, item.selected, animated, if (steering) RightStick.x else 0f, if (steering) RightStick.y else 0f,
        )

        if (!animated || !placed && !lifting) {
            slot.grow = growTarget; slot.roll = 0f; slot.yaw = yawTarget
            slot.growVelocity = 0f; slot.rollVelocity = 0f; slot.yawVelocity = 0f
        } else {
            val stiffness = if (item.follow) FOLLOW_STIFFNESS else GROW_STIFFNESS
            val damping = if (item.follow) 2f * sqrt(FOLLOW_STIFFNESS) else GROW_DAMPING
            // A late layout can span two display frames. The focus spring needs both steps.
            val steps = if (dt > 1f / 45f) 2 else 1
            val h = dt / steps
            repeat(steps) {
                slot.rollVelocity += (LEAN_STIFFNESS * (rollTarget - slot.roll) - LEAN_DAMPING * slot.rollVelocity) * h
                slot.roll += slot.rollVelocity * h
                slot.yawVelocity += (LEAN_STIFFNESS * (yawTarget - slot.yaw) - LEAN_DAMPING * slot.yawVelocity) * h
                slot.yaw += slot.yawVelocity * h
                slot.growVelocity += (stiffness * (growTarget - slot.grow) - damping * slot.growVelocity) * h
                slot.grow += slot.growVelocity * h
            }
        }

        val model = slot.model
        val x = item.centerX + rowLead.shift
        // Fit after motion prediction: lastX must still measure the full row travel.
        val edge = if (eyeOnCursor) ShelfEdge.fit(x + item.slotWidth / 2f, item.slotWidth) else ShelfEdge.Full
        val scale = item.size * slot.grow * edge.scale / model.extent
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, x + edge.shift(item.slotWidth), -item.bottom, 0f)
        if (slot.roll != 0f) Matrix.rotateM(matrix, 0, Math.toDegrees(slot.roll.toDouble()).toFloat(), 0f, 0f, 1f)
        Matrix.rotateM(matrix, 0, Math.toDegrees((slot.yaw + slot.turn.yaw).toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.scaleM(matrix, 0, scale, scale, scale)
        // Tipped about its own middle, not its foot: the case turns in the hand, it does not fall over.
        if (slot.turn.pitch != 0f) {
            Matrix.translateM(matrix, 0, 0f, model.half[1], 0f)
            Matrix.rotateM(matrix, 0, Math.toDegrees(slot.turn.pitch.toDouble()).toFloat(), 1f, 0f, 0f)
            Matrix.translateM(matrix, 0, 0f, -model.half[1], 0f)
        }
        Matrix.translateM(matrix, 0, -model.center[0], -(model.center[1] - model.half[1]), -model.center[2])
        if (!slot.pose.contentEquals(matrix)) {
            transforms.setTransform(transforms.getInstance(slot.instance.root), matrix)
            System.arraycopy(matrix, 0, slot.pose, 0, 16)
        }

        return shifted || spinning ||
            abs(slot.rollVelocity) > 0.002f || abs(rollTarget - slot.roll) > 0.001f ||
            abs(slot.yawVelocity) > 0.002f || abs(yawTarget - slot.yaw) > 0.001f ||
            abs(slot.growVelocity) > 0.002f || abs(growTarget - slot.grow) > 0.0005f
    }

    private fun hand(slot: Slot) {
        val held = CaseZoom.hand
        if (held != null && held.key == slot.key && held.yaw == slot.turn.yaw && held.pitch == slot.turn.pitch) return
        CaseZoom.hand = CaseHand(slot.key, slot.turn.yaw, slot.turn.pitch)
    }

    fun handBack(key: String) {
        val slot = slots[key] ?: return
        CaseZoom.hand = slot.turn.handBack(key, CaseZoom.row?.slots?.get(key)?.turn)
    }

    /** Turns [key] back to its front with the homing spring, whichever face it was left on. */
    fun faceFront(key: String) {
        val slot = slots[key] ?: return
        if (slot.turn.facesFront) return
        slot.turn.faceFront()
        dirty = true
    }

    /** The case's height over the size it is drawn at: a DS case is wider than tall, so it fills less than its size. */
    fun heightShare(key: String): Float? {
        val model = slots[key]?.model ?: return null
        return model.half[1] / max(model.half[0], model.half[1])
    }

    /**
     * Where [key] shows in this view's pixels, its eight corners put through its pose and the perspective: the
     * front face, nearer the eye, shows larger than the size the case was placed at.
     */
    fun screenRect(key: String): android.graphics.RectF? {
        val slot = slots[key] ?: return null
        if (width == 0 || height == 0) return null
        val (ex, ey, d) = Triple(eye[0], eye[1], eye[2])
        val m = slot.model
        val corner = FloatArray(4)
        val world = FloatArray(4)
        val out = android.graphics.RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
            corner[0] = m.center[0] + sx * m.half[0]
            corner[1] = m.center[1] + sy * m.half[1]
            corner[2] = m.center[2] + sz * m.half[2]
            corner[3] = 1f
            Matrix.multiplyMV(world, 0, slot.pose, 0, corner, 0)
            val s = d / (d - world[2])
            val px = ex + (world[0] - ex) * s
            val py = ey - (world[1] + ey) * s
            out.union(px, py)
        }
        return out
    }

    fun facesFront(key: String): Boolean {
        val slot = slots[key] ?: return true
        return slot.turn.facesFront
    }

    private fun create(item: ShelfItem, name: String): Slot? {
        if (name !in models) {
            models[name] = null
            modelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                models[name] = ShelfEngine.model(context, name).await()
                wake()
            }
        }
        val model = models[name] ?: return null
        val instance = ShelfEngine.borrow(model) ?: return null
        instance.boxColor(artworkStore.shellColors(item.rom).box)
        val slot = Slot(item.key, item.rom, model, instance)
        slot.firstPrint = animated && !lifting && SplashGate.firstPrints.pending(item.key)
        slot.showing = !item.hidden
        slot.grow = if (item.selected) GROW else 1f
        slot.yaw = if (item.selected) SELECTED_YAW else REST_YAW
        // A case passing between the row and the zoom keeps the turn it had.
        CaseZoom.hand?.takeIf { it.key == item.key && item.selected }?.let { slot.turn.take(it.yaw, it.pitch) }
        prepareFront(slot)
        slots[item.key] = slot
        val fromRow = if (lifting && animated) CaseZoom.row?.slots?.get(item.key) else null
        fromRow?.ink?.sheet?.let {
            slot.firstPrint = fromRow.firstPrint
            attachInk(slot, it)
        }
        covers[item.key]?.let { paint(slot, it) }
        updateVisibility(slot)
        if (!item.hidden) prepareInk(slot)
        return slot
    }

    private fun prepareInk(slot: Slot) {
        if (!running || slot.ink != null) return
        val cover = slot.cover
        if (!slot.firstPrint && cover?.front != null && cover.spine != null &&
            (cover.back != null || slot.turn.facesFront && (slot.key != selectedKey || scrollingNow))) {
            slot.inkJob?.cancel()
            return
        }
        if (slot.inkJob?.isActive == true) return
        slot.inkJob = modelScope.launch {
            val material = ShelfEngine.ink(context).await()
            val (face, spine) = withContext(eu.emufii.app.ImageWork) {
                ink.face(slot.rom, slot.model.half[0] / slot.model.half[1]) to ink.spine(slot.rom)
            }
            attachInk(slot, InkSheet(material, engine.upload(face), engine.upload(spine)))
            slot.cover?.let { paint(slot, it) }
            dirty = true
        }
    }

    private fun attachInk(slot: Slot, sheet: InkSheet) {
        slot.ink = CaseInk(engine, slot, sheet, sampler)
        inkSlots.add(slot)
        updateVisibility(slot)
    }

    private fun finishPrint(slot: Slot, ink: CaseInk) {
        if (slot.firstPrint && ink.frontReady) {
            SplashGate.firstPrints.finish(slot.key)
            slot.firstPrint = false
        }
        if (ink.finished) removeInk(slot)
    }

    private fun removeInk(slot: Slot) {
        slot.ink?.release() ?: return
        slot.ink = null
        slot.playingInk = false
        inkSlots.remove(slot)
    }

    private fun free(slot: Slot) {
        val instance = slot.instance
        slot.showing = false
        updateVisibility(slot)
        slot.inkJob?.cancel()
        if (slot.playingInk) slot.ink?.sheet?.pause()
        removeInk(slot)
        val blank = ShelfEngine.blank
        instance.textures(blank, blank, blank, sampler)
        slot.model.spare += slot.instance
    }

    private fun paint(slot: Slot, faces: Faces, reveal: Boolean = animated) {
        slot.cover = faces
        val blank = ShelfEngine.blank
        slot.instance.textures(faces.front ?: blank, faces.back ?: blank, faces.spine ?: blank, sampler)
        slot.ink?.let { ink ->
            ink.cover(faces, reveal, slot.firstPrint)
            finishPrint(slot, ink)
        }
        if (slot.showing) prepareInk(slot)
        updateVisibility(slot)
    }

    private fun updateVisibility(slot: Slot) {
        val cover = slot.cover
        val printed = cover?.front != null && cover.spine != null && (cover.back != null || slot.turn.facesFront)
        val visible = slot.showing && (slot.ink != null || printed && !slot.firstPrint)
        if (slot.inScene == visible) return
        slot.inScene = visible
        settledFrame = 0L
        if (visible) {
            scene.addEntities(slot.instance.entities)
            awaitingLatch[slot.key] = drawn
        } else {
            scene.removeEntities(slot.instance.entities)
            awaitingLatch.remove(slot.key)
            presented.remove(slot.key)
        }
    }

    private fun trimCovers(keep: String? = null) {
        if (coverBytes <= MAX_COVER_BYTES && covers.size <= MAX_COVERS) return
        fun evict(includeNearby: Boolean) {
            val iterator = covers.entries.iterator()
            while ((coverBytes > MAX_COVER_BYTES || covers.size > MAX_COVERS) && iterator.hasNext()) {
                val (key, faces) = iterator.next()
                if (key == keep || slots[key]?.cover === faces || !includeNearby && key in feeds) continue
                faces.release(engine)
                feeds[key]?.let {
                    it.jacket.value = null
                    if (!faces.preview) requests.evicted(key)
                }
                coverBytes -= faces.bytes
                iterator.remove()
            }
        }
        evict(false)
        evict(true)
    }

    private fun Bitmap.textureBytes(): Long {
        var w = width
        var h = height
        var bytes = 0L
        while (true) {
            bytes += w.toLong() * h * 4
            if (w == 1 && h == 1) return bytes
            w = max(1, w / 2)
            h = max(1, h / 2)
        }
    }

    private fun frameCamera() {
        if (!eyeSet) {
            eye[0] = width / 2f; eye[1] = height / 2f; eye[2] = height * CAMERA_DISTANCE * depth
        }
        aim()
    }

    /** A perspective that maps the z = 0 plane onto the view's pixels: x right, y down as -y, cases stood at z = 0. */
    private fun aim() {
        if (width == 0 || height == 0) return
        val (x, y, d) = Triple(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble())
        val near = d * 0.2
        val k = near / d
        camera.setProjection(Camera.Projection.PERSPECTIVE, (-x - overscan) * k, (width + overscan - x) * k, (y - height) * k, y * k, near, d * 3.0)
        camera.lookAt(x, -y, d, x, -y, 0.0, 0.0, 1.0, 0.0)
    }

    private fun editionFace(face: Bitmap, edition: Boolean): Bitmap {
        if (!edition) return face
        val canvas = Canvas(face)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val top = face.height * .82f
        paint.color = 0xEE111019.toInt()
        canvas.drawRect(0f, top, face.width.toFloat(), face.height.toFloat(), paint)
        paint.color = android.graphics.Color.WHITE
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = face.height * .072f
        val label = "Emufii Edition"
        if (paint.measureText(label) > face.width * .9f) paint.textSize *= face.width * .9f / paint.measureText(label)
        canvas.drawText(label, face.width / 2f, (top + face.height) / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
        return face
    }

    private fun faceBitmap(source: Bitmap, aspect: Float, whole: Boolean, contain: Boolean = false): Bitmap {
        val h = FACE_PX
        val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        val w = (h * aspect).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (whole || contain) {
            canvas.drawColor(if (whole) 0xFFF1F3F5.toInt() else 0xFF33383B.toInt())
            val fit = min(w.toFloat() / soft.width, h.toFloat() / soft.height) * if (whole) 0.8f else 1f
            val dw = soft.width * fit
            val dh = soft.height * fit
            if (soft.width <= 64) paint.isFilterBitmap = false
            canvas.drawBitmap(soft, null, RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), paint)
        } else {
            val ratio = soft.width.toFloat() / soft.height
            val crop = if (ratio > aspect) {
                val cw = (soft.height * aspect).toInt()
                Rect((soft.width - cw) / 2, 0, (soft.width + cw) / 2, soft.height)
            } else {
                val ch = (soft.width / aspect).toInt()
                Rect(0, (soft.height - ch) / 2, soft.width, (soft.height + ch) / 2)
            }
            canvas.drawBitmap(soft, crop, Rect(0, 0, w, h), paint)
        }
        if (soft !== source) soft.recycle()
        return out
    }

}

private fun Engine.upload(bitmap: Bitmap): Texture {
    val levels = Int.SIZE_BITS - Integer.numberOfLeadingZeros(max(bitmap.width, bitmap.height))
    val texture = Texture.Builder()
        .width(bitmap.width)
        .height(bitmap.height)
        .levels(levels)
        .sampler(Texture.Sampler.SAMPLER_2D)
        .format(Texture.InternalFormat.SRGB8_A8)
        .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
        .build(this)
    TextureHelper.setBitmap(this, texture, 0, bitmap)
    texture.generateMipmaps(this)
    return texture
}

internal inline fun <T> nextShelfUpload(
    queue: Collection<T>, detailsAllowed: Boolean, needsFront: (T) -> Boolean, visible: (T) -> Boolean, selected: (T) -> Boolean,
): T? {
    val current = queue.firstOrNull { selected(it) && visible(it) }
    if (current != null && needsFront(current)) return current
    queue.firstOrNull { visible(it) && needsFront(it) }?.let { return it }
    queue.firstOrNull(needsFront)?.let { return it }
    return if (detailsAllowed) current else null
}

internal const val FACE_PX = 1024
private const val PREVIEW_PX = 160
private const val LIGHT_SKY = 14_000f
private const val LIGHT_SUN = 28_000f
private const val HANDOVER_WAIT_NS = 8_000_000L
private const val UI_SLACK_NS = 2_000_000L
private const val UPLOAD_SLACK_NS = 4_000_000L
private const val LATE_FRAMES = 3
private const val PUSH_TICKS = 4
private const val MAX_LAG_TICKS = 16
private const val STILL_SPEED = 40f
private const val MAX_COVERS = 24
private const val MAX_COVER_BYTES = 96L * 1024 * 1024
private const val SPARE_CASES = 8
private const val GROW = 1.15f
private const val CAMERA_DISTANCE = 3.2f
private const val REST_YAW = 0.38f
private const val SELECTED_YAW = 0.12f
private const val ROLL_PER_SPEED = 0.00014f
private const val MAX_ROLL = 0.265f
private const val YAW_PER_SPEED = 0.000105f
private const val MAX_YAW = 0.31f
private const val CURSOR_SHARE = 0.9f
/** In cover widths: the selected case leans in full, its neighbours a tenth, the rest stand. */
private const val LEAN_REACH = 0.75f
private const val CURSOR_STIFFNESS = 260f
private const val LEAN_STIFFNESS = 140f
private const val LEAN_DAMPING = 13f
private const val GROW_STIFFNESS = 220f
private const val GROW_DAMPING = 21f
private const val FOLLOW_STIFFNESS = 900f

private val retailDimensions = mapOf(
    "retail-jewel" to Triple(142f, 125f, 10f), "retail-keep" to Triple(135f, 190f, 15f),
    "retail-clamshell" to Triple(135f, 175f, 25f), "retail-pocket" to Triple(125f, 125f, 22f),
    "retail-bluray" to Triple(135f, 171f, 14f),
    "retail-portable" to Triple(105f, 135f, 12f), "retail-bigbox" to Triple(190f, 235f, 36f),
)
private val retailAspects = retailDimensions.mapValues { (_, dimensions) -> dimensions.first / dimensions.second }
private val SPINE_SHARE = retailDimensions.mapValues { (_, dimensions) -> dimensions.third / (2 * dimensions.first + dimensions.third) } + mapOf(
    "nes" to 25f / 281f, "snes" to 32f / 388f, "n64" to 32f / 388f,
    "gb" to 25f / 275f, "gba" to 25f / 275f,
    "gamecube" to 14f / 284f, "wii" to 14f / 284f, "wiiu" to 14f / 284f,
    "psp" to 14f / 222f, "switch" to 8.67f / 217.87f, "ps2" to 0.014f / 0.284f,
    "ds" to 0.020f / 0.290f, "three_ds" to 0.012f / 0.282f,
)

// The printable plane is narrower than the plastic shell.
internal fun spineWidth(model: String, height: Int): Int {
    val aspect = when (model) {
        "switch" -> 7.9f / 162f
        "ds" -> 18f / 115f
        "three_ds" -> 10.8f / 116f
        "gamecube", "wii", "wiiu" -> 13f / 186f
        "psp" -> 13f / 173f
        "ps2" -> 12.5f / 182f
        else -> {
            val share = SPINE_SHARE.getValue(model)
            2f * FACE_ASPECT.getValue(model) * share / (1f - share)
        }
    }
    return (height * aspect).roundToInt().coerceAtLeast(1)
}

// A sleeve as printed, front width over height: GameTDB's DS and 3DS fronts are 768 by 680 with an 80 px spine
// between them in the 1616 px wrap, thinner than the model's case.
private val PRINT_ASPECT = retailAspects + mapOf(
    "nes" to 128f / 178f, "snes" to 178f / 128f, "n64" to 178f / 128f,
    "gb" to 1f, "gba" to 1f,
    "gamecube" to 486f / 680f, "wii" to 486f / 680f, "wiiu" to 486f / 680f,
    "psp" to 100f / 173f, "switch" to 1166f / 1888f, "ps2" to 0.135f / 0.19f,
    "ds" to 768f / 680f, "three_ds" to 768f / 680f,
)

/** The spine's share of a wrap scan, read off the scan: what is left once two printed faces are taken out. */
internal fun wrapSpineShare(model: String, width: Int, height: Int): Float {
    val share = 1f - 2f * height * PRINT_ASPECT.getValue(model) / width
    return if (share in 0.02f..0.12f) share else SPINE_SHARE.getValue(model)
}
internal val FACE_ASPECT = retailAspects + mapOf(
    "nes" to 128f / 178f, "snes" to 178f / 128f, "n64" to 178f / 128f,
    "gb" to 1f, "gba" to 1f,
    "gamecube" to 131f / 186f, "wii" to 131f / 186f, "wiiu" to 131f / 186f,
    "psp" to 100f / 173f, "switch" to 95.4f / 160f, "ps2" to 0.135f / 0.19f,
    "ds" to 0.128f / 0.115f, "three_ds" to 0.129f / 0.116f,
)
