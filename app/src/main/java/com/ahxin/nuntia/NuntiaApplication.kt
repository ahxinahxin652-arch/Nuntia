package com.ahxin.nuntia

import android.app.Application
import com.ahxin.nuntia.di.allAppModules
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/**
 * Nuntia 应用全局入口类。
 *
 * @description 负责在进程启动时初始化 Koin 依赖注入容器，装配核心调度、数据库、音频引擎与 ViewModel 模块。
 * @author Ahxin
 * @date 2026-11-24
 */
class NuntiaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@NuntiaApplication)
            modules(allAppModules)
        }
    }
}
