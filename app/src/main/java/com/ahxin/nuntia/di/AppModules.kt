package com.ahxin.nuntia.di

import androidx.room.Room
import com.ahxin.nuntia.core.audio.AudioVibrationEngine
import com.ahxin.nuntia.core.audio.CallStateDetector
import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.audio.NotificationIdRegistry
import com.ahxin.nuntia.core.audio.VibratorCompat
import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.common.SystemNuntiaClock
import com.ahxin.nuntia.core.common.backup.BackupManager
import com.ahxin.nuntia.core.cron.CronValidator
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.NuntiaDatabase
import com.ahxin.nuntia.core.database.TaskRepository
import com.ahxin.nuntia.core.database.TodoRepository
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshotCollector
import com.ahxin.nuntia.core.rom.RomCompatStrategy
import com.ahxin.nuntia.core.rom.RomStrategyProvider
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.core.scheduler.AlarmScheduler
import com.ahxin.nuntia.core.scheduler.FallbackReminderDeliverer
import com.ahxin.nuntia.core.scheduler.ReminderAlertStateHolder
import com.ahxin.nuntia.core.scheduler.ReminderQueueManager
import com.ahxin.nuntia.feature.cron.editor.TaskEditorViewModel
import com.ahxin.nuntia.feature.cron.list.HomeViewModel
import com.ahxin.nuntia.feature.cron.reminder.OverlayPopupManager
import com.ahxin.nuntia.feature.logs.LogsViewModel
import com.ahxin.nuntia.feature.settings.AlarmSlotPreviewViewModel
import com.ahxin.nuntia.feature.settings.SettingsViewModel
import com.ahxin.nuntia.feature.todo.editor.TodoEditorViewModel
import com.ahxin.nuntia.feature.todo.list.TodoViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Koin 依赖注入模块装配定义。
 *
 * @description 分层装配核心引擎（时钟、ROM 适配策略、Cron 校验、音频文件与备份）、本地持久层、调度通知层与各页面 ViewModel。
 * @author Ahxin
 * @date 2026-11-24
 */
val coreModule = module {
    single<NuntiaClock> { SystemNuntiaClock() }
    single<RomCompatStrategy> { RomStrategyProvider.current() }
    single { CronValidator(get()) }
    single { AudioFileManager(androidContext()) }
    single { BackupManager() }
}

val dataModule = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            NuntiaDatabase::class.java,
            NuntiaDatabase.DATABASE_NAME
        )
            .addMigrations(
                NuntiaDatabase.MIGRATION_1_2,
                NuntiaDatabase.MIGRATION_2_3,
                NuntiaDatabase.MIGRATION_3_4,
                NuntiaDatabase.MIGRATION_4_5
            )
            .build()
    }
    single { get<NuntiaDatabase>().cronTaskDao() }
    single { get<NuntiaDatabase>().todoDao() }
    single { get<NuntiaDatabase>().reminderLogDao() }
    single { UserPreferencesRepository(androidContext()) }
    single { TriggerEnvSnapshotCollector(androidContext(), get(), get()) }
    single { LogRepository(get(), get(), get()) }
    single {
        TaskRepository(
            taskDao = get(),
            todoDao = get(),
            prefsRepo = get(),
            clock = get(),
            cronValidator = get(),
            audioFileManager = get(),
            backupManager = get(),
            alarmRescheduler = get(),
            logRepository = get()
        )
    }
    single {
        TodoRepository(
            todoDao = get(),
            taskDao = get(),
            clock = get(),
            audioFileManager = get(),
            notificationHelper = get(),
            alarmRescheduler = get()
        )
    }
}

val schedulerModule = module {
    single { AlarmScheduler(androidContext(), get(), get(), get(), get(), get()) } bind AlarmRescheduler::class
    single {
        FallbackReminderDeliverer(
            taskDao = get(),
            todoDao = get(),
            prefsRepo = get(),
            logRepository = get(),
            notificationHelper = get(),
            vibratorCompat = get(),
            callStateDetector = get(),
            alarmScheduler = get(),
            clock = get()
        )
    }
    single { ReminderQueueManager() }
    single { ReminderAlertStateHolder() }
    single { NotificationIdRegistry() }
    single { VibratorCompat(androidContext()) }
    single { CallStateDetector(androidContext()) }
    single { NotificationHelper(androidContext(), get(), get()) }
    single { AudioVibrationEngine(androidContext(), get(), get(), get()) }
    single { OverlayPopupManager(androidContext()) }
}

val viewModelModule = module {
    viewModel { HomeViewModel(get(), get(), get(), get()) }
    viewModel { TaskEditorViewModel(get(), get(), get(), get(), get()) }
    viewModel { TodoViewModel(get(), get(), get()) }
    viewModel { TodoEditorViewModel(get(), get(), get(), get(), get()) }
    viewModel { LogsViewModel(get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get(), get()) }
    viewModel { AlarmSlotPreviewViewModel(get(), get()) }
}

val allAppModules = listOf(coreModule, dataModule, schedulerModule, viewModelModule)
