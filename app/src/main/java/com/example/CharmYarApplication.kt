package com.example

import android.app.Application
import com.example.di.AppContainer

class CharmYarApplication : Application() {

    val container: AppContainer by lazy {
        AppContainer(applicationContext)
    }
}
