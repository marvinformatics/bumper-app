package com.velo.bumperapp

import android.app.Application
import com.velo.bumperapp.push.Push
import com.velo.bumperapp.push.PushConfig

/** The app process; starts push when the build carries a Firebase config. */
open class BumperApp : Application() {
  open val pushConfig: PushConfig?
    get() = PushConfig.ofBuild()

  override fun onCreate() {
    super.onCreate()
    pushConfig?.let { Push.start(this, it) }
  }
}
