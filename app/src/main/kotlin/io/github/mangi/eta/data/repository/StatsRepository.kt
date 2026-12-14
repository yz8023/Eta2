package io.github.mangi.eta.data.repository

import android.content.Context

/** 统计页需要的轻量计数；启动次数独立于会话数据库保存。 */
internal object StatsRepository {
    private const val PREFERENCES = "eta_stats"
    private const val LAUNCH_COUNT = "launch_count"

    fun incrementLaunchCount(context: Context) {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        preferences.edit().putInt(LAUNCH_COUNT, preferences.getInt(LAUNCH_COUNT, 0) + 1).apply()
    }

    fun launchCount(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getInt(LAUNCH_COUNT, 0)
}
