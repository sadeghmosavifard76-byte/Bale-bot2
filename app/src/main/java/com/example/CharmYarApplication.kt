package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleFileCoilFetcher
import com.example.data.remote.BaleFileCoilKeyer
import com.example.di.AppContainer

class CharmYarApplication : Application(), ImageLoaderFactory {

    val container: AppContainer by lazy {
        AppContainer(applicationContext)
    }

    override fun newImageLoader(): ImageLoader {
        val maskedHttpClient = BaleBotService.defaultOkHttpClient()
        return ImageLoader.Builder(this)
            .okHttpClient(maskedHttpClient)
            .components {
                add(BaleFileCoilKeyer())
                add(
                    BaleFileCoilFetcher.Factory(
                        okHttpClient = maskedHttpClient,
                        tokenProvider = { container.secretStore.readNow().botToken },
                        baleService = container.baleService
                    )
                )
            }
            .crossfade(true)
            .build()
    }
}
