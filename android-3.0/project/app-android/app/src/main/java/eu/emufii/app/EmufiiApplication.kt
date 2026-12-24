package eu.emufii.app

import eu.emufii.app.artwork.CoverTone
import android.app.Application
import kotlinx.coroutines.launch
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import eu.emufii.app.crashlogger.CrashLogger
import kotlinx.coroutines.asCoroutineDispatcher
import okio.Path.Companion.toOkioPath

class EmufiiApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        val process = Application.getProcessName()
        if (process == "$packageName:round" || process == "$packageName:jingles") return
        eu.emufii.app.ds.DsPlayerUi.install()
        registerActivityLifecycleCallbacks(object:Application.ActivityLifecycleCallbacks {
            private fun embedded(activity:android.app.Activity)=activity is com.mpds.online.HleGameActivity ||
                activity is com.mpds.online.BottomScreenActivity
            override fun onActivityStarted(activity:android.app.Activity) {if(embedded(activity))eu.emufii.app.notify.AppForeground.embedded(activity,started=true)}
            override fun onActivityStopped(activity:android.app.Activity) {if(embedded(activity))eu.emufii.app.notify.AppForeground.embedded(activity,started=false)}
            override fun onActivityResumed(activity:android.app.Activity) {if(embedded(activity))eu.emufii.app.notify.AppForeground.embedded(activity,resumed=true)}
            override fun onActivityPaused(activity:android.app.Activity) {if(embedded(activity))eu.emufii.app.notify.AppForeground.embedded(activity,resumed=false)}
            override fun onActivityDestroyed(activity:android.app.Activity) {if(embedded(activity))eu.emufii.app.notify.AppForeground.embedded(activity,resumed=false,started=false)}
            override fun onActivityCreated(activity:android.app.Activity,state:android.os.Bundle?) {}
            override fun onActivitySaveInstanceState(activity:android.app.Activity,state:android.os.Bundle) {}
        })
        // Filament's libraries, loaded ahead of the first carousel: on the main thread they held it some 300 ms each.
        kotlin.concurrent.thread(name = "warm-3d") {
            runCatching { com.google.android.filament.Filament.init(); com.google.android.filament.gltfio.Gltfio.init() }
        }
        kotlin.concurrent.thread(name = "warm-dbs") {
            eu.emufii.app.artwork.ArtworkPreload.restore(this)
            eu.emufii.app.compat.CompatCheck.warm(this)
            eu.emufii.app.meta.MetaCheck.warm(this)
        }
        val account = eu.emufii.app.profile.DiscordAccount.get(this)
        eu.emufii.discord.DiscordSocial.install({ answer -> account.socialToken(answer) })
        // The SDK's own refresh token, from when Discord was linked a second time on the device: no longer used.
        deleteSharedPreferences("emufii_discord")
        eu.emufii.app.audio.Mixer.get(this).bind(eu.emufii.app.audio.MixerChannel.VOICE) {
            eu.emufii.discord.DiscordSocial.voice.setVolume(it)
        }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate).launch {
            var duck: AutoCloseable? = null
            eu.emufii.discord.DiscordSocial.voice.speakers.collect { speakers ->
                if (speakers.isEmpty()) { duck?.close(); duck = null }
                else if (duck == null) duck = eu.emufii.app.audio.Mixer.get(this@EmufiiApplication)
                    .duck(eu.emufii.app.audio.MixerChannel.MUSIC, "discord-voice", 0.35f)
            }
        }
        CrashLogger.initialize(this)
        eu.emufii.app.theme.ThemeStore.init(this)
        eu.emufii.app.network.RelayRegions.init(this)
        eu.emufii.app.network.CoordinatorClient.identityKey =
            eu.emufii.app.profile.AvatarSync.get(this).ownerKey()
        eu.emufii.app.settings.EmufiiOnline.init(this)
        eu.emufii.app.meet.Meet.restore(this)
        eu.emufii.app.party.PartyController.install(this)
        eu.emufii.app.party.VoiceSession.attach(this)
        eu.emufii.app.social.DiscordFriendLinks.get(this).start()
        // Its state has to exist before the first composition.
        CoverTone.warm(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // OkHttp's default five calls per host made the selected game's hero queue behind every sleeve,
                // back and spine the shelf asks LaunchBox for at launch.
                add(OkHttpNetworkFetcherFactory(callFactory = {
                    okhttp3.OkHttpClient.Builder()
                        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 48; maxRequestsPerHost = 12 })
                        .addInterceptor { chain ->
                            val request = chain.request().newBuilder().header("User-Agent", eu.emufii.app.artwork.ART_USER_AGENT).build()
                            chain.proceed(request).also { response ->
                                if ((response.code == 404 || response.code == 410) &&
                                    (eu.emufii.app.artwork.physicalArtHost(request.url.host) || eu.emufii.app.artwork.SteamGridDb.isArtworkUrl(request.url.toString()))) {
                                    eu.emufii.app.artwork.MissingArtwork.record(context, request.url.toString())
                                }
                            }
                        }
                        .addInterceptor(eu.emufii.app.artwork.PhysicalHostGate())
                        .addNetworkInterceptor { chain ->
                            val request = chain.request()
                            if (appCatalogue.blocked(request.url.host, request.url.encodedPath)) {
                                throw java.io.IOException("Unavailable artwork source")
                            }
                            chain.proceed(request)
                        }
                        .build()
                }))
                // GIF pictures, Discord's and friends', play instead of showing their first frame.
                add(AnimatedImageDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder().maxSizePercent(context, 0.25).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    // A scanned sleeve weighs up to 8 MB, and a case's front, back, spine and wrap 1.8 MB on average: 88 games
                    // filled 512 MB once SteamGridDB's heroes and logos were in it too. Those now live reduced apart.
                    .maxSizeBytes(1024L * 1024 * 1024)
                    .build()
            }
            .decoderCoroutineContext(ImageWork)
            .crossfade(true)
            .build()
}

/**
 * Where pictures are decoded and cut: two threads, below the UI's priority. On Dispatchers.Default, a first pass
 * along a console decoded eight heroes and sleeves at once on the Thor's eight cores, and the frames of both screens
 * waited for a core behind them.
 */
internal val ImageWork: kotlinx.coroutines.CoroutineDispatcher = java.util.concurrent.Executors.newFixedThreadPool(2) { task ->
    Thread({
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        task.run()
    }, "ImageWork").apply { isDaemon = true }
}.asCoroutineDispatcher()
