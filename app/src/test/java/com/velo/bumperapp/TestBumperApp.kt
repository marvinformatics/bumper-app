package com.velo.bumperapp

import com.velo.bumperapp.push.PushConfig

/** The app under Robolectric: push stays off even when the build found a Firebase config. */
class TestBumperApp : BumperApp() {
  override val pushConfig: PushConfig? = null
}
