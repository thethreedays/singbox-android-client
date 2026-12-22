package io.github.thethreedays.singboxclient

import android.os.Looper
import org.robolectric.Shadows.shadowOf

/**
 * 首页有无限动画，idle() 会一直等下一帧。
 * 这里只跑已经入队的任务，并留出时间给 IO 线程把结果送回主线程。
 */
fun pumpMain(durationMs: Long = 40) {
    val shadow = shadowOf(Looper.getMainLooper())
    val deadline = System.nanoTime() + durationMs * 1_000_000
    while (System.nanoTime() < deadline) {
        if (shadow.isIdle) {
            Thread.sleep(5)
        } else {
            shadow.runOneTask()
        }
    }
}
