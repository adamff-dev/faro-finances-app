package com.faro.finanzas

import android.app.Application
import android.content.Context
import com.faro.finanzas.data.DataProtectionManager
import com.faro.finanzas.data.PortfolioRepository
import com.faro.finanzas.data.SecureSecretStore
import com.faro.finanzas.data.SettingsRepository
import com.faro.finanzas.drive.DriveApi
import com.faro.finanzas.drive.DriveAuthManager
import com.faro.finanzas.drive.DriveSyncManager
import com.faro.finanzas.quotes.QuoteCacheStore
import com.faro.finanzas.quotes.QuoteService
import java.io.File

class FaroApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Manual dependency container shared by the UI and the background Drive worker. */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val secureStore = SecureSecretStore(appContext)
    val settingsRepository = SettingsRepository(appContext, secureStore)
    val dataProtection = DataProtectionManager(appContext)
    val portfolioRepository = PortfolioRepository(appContext, dataProtection)
    val driveAuthManager = DriveAuthManager(appContext)
    val driveApi = DriveApi()
    val quoteCache = QuoteCacheStore(File(appContext.filesDir, "quote_cache.json"), protection = dataProtection)
    val quoteService = QuoteService(cache = quoteCache)
    val driveSyncManager = DriveSyncManager(
        appContext,
        portfolioRepository,
        settingsRepository,
        secureStore,
        dataProtection,
        driveAuthManager,
        driveApi,
    )
}
