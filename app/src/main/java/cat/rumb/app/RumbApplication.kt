package cat.rumb.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import cat.rumb.app.data.endurain.EndurainRepository
import cat.rumb.app.data.prefs.EndurainPreferences
import cat.rumb.app.data.prefs.WebDavPreferences
import cat.rumb.app.data.tracks.CompetitionRepository
import cat.rumb.app.data.tracks.RumbDatabase
import cat.rumb.app.data.tracks.TrackRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

/**
 * Application + lightweight service locator. Avoids a DI framework to keep the build simple;
 * singletons are created lazily and shared across Activities.
 */
class RumbApplication : Application() {

    val premiumManager: cat.rumb.app.data.premium.PremiumManager by lazy {
        cat.rumb.app.data.premium.PremiumManager(this)
    }

    val database: RumbDatabase by lazy {
        Room.databaseBuilder(this, RumbDatabase::class.java, "rumb.db")
            .addMigrations(RumbDatabase.MIGRATION_1_2, RumbDatabase.MIGRATION_2_3, RumbDatabase.MIGRATION_3_4, RumbDatabase.MIGRATION_4_5, RumbDatabase.MIGRATION_5_6, RumbDatabase.MIGRATION_6_7, RumbDatabase.MIGRATION_7_8, RumbDatabase.MIGRATION_8_9, RumbDatabase.MIGRATION_9_10, RumbDatabase.MIGRATION_10_11, RumbDatabase.MIGRATION_11_12, RumbDatabase.MIGRATION_12_13, RumbDatabase.MIGRATION_13_14)
            .build()
    }
    val trackRepository: TrackRepository by lazy {
        TrackRepository(database.followTrackDao(), contentResolver)
    }
    val competitionRepository: CompetitionRepository by lazy {
        CompetitionRepository(database.competitionDao(), trackRepository) {
            cat.rumb.app.data.tracks.ActivityTypes.decodeCustom(
                cat.rumb.app.data.prefs.ViewerPreferences.get(this).customActivityTypesJson,
            )
        }
    }
    val endurainRepository: EndurainRepository by lazy {
        EndurainRepository(EndurainPreferences.get(this))
    }
    // Weight-control module (self-contained; remove this line to drop the feature's repository).
    val weightRepository: cat.rumb.app.scale.WeightRepository by lazy {
        cat.rumb.app.scale.WeightRepository(database.weighInDao())
    }
    val routingRepository: cat.rumb.app.data.routing.RoutingRepository by lazy {
        cat.rumb.app.data.routing.RoutingRepository(this)
    }

    override fun onCreate() {
        super.onCreate()
        premiumManager.start()
        cat.rumb.app.data.debug.DebugLog.install(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        // Migrate old sync settings even if the user never reopens the settings screen.
        CoroutineScope(Dispatchers.IO).launch {
            EndurainPreferences.get(this@RumbApplication).isConfigured
            WebDavPreferences.get(this@RumbApplication).isConfigured
            cat.rumb.app.wear.recoverWearTransfers(this@RumbApplication)
        }
        // MapLibre requires a one-time init before any MapView is created.
        MapLibre.getInstance(this)
        cat.rumb.app.data.debug.DebugLog.i("App", "MapLibre inicialitzat")
        // OpenStreetMap (and others) return HTTP 403 "Access blocked" to generic user agents. Identify
        // the app per OSM's tile usage policy so its tiles load. Applies to all MapLibre HTTP requests.
        HttpRequestUtil.setOkHttpClient(
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    chain.proceed(
                        chain.request().newBuilder()
                            .header(
                                "User-Agent",
                                "Rumb/${BuildConfig.VERSION_NAME} (github.com/borborborja/rumb)",
                            )
                            .build(),
                    )
                }
                .build(),
        )
        // Apply the user's online-map (ambient) tile-cache budget so browsing caches within it.
        cat.rumb.app.data.map.MapCache.applyAmbientSize(
            this,
            cat.rumb.app.data.prefs.ViewerPreferences.get(this).mapCacheSizeMb,
        )
        // Load user-entered tile API keys so keyed base maps (e.g. Tracestrack) can resolve `{key}`.
        cat.rumb.app.data.map.TileApiKeys.load(cat.rumb.app.data.prefs.ViewerPreferences.get(this)::mapApiKeyFor)
        // Resolve pending municipalities only after the user has enabled online geocoding.
        if (cat.rumb.app.data.prefs.ViewerPreferences.get(this).onlineGeocodingEnabled) {
            cat.rumb.app.data.tracks.TrackMetadataBackfillWorker.enqueue(this)
        }
    }

    companion object {
        fun from(context: Context): RumbApplication =
            context.applicationContext as RumbApplication
    }
}
