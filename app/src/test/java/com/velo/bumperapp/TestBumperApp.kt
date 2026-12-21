package com.velo.bumperapp

import com.velo.bumperapp.push.PushConfig

/**
 * The app under Robolectric: push is off when the process starts, even when the build found a
 * Firebase config. A test may set [pushConfig] afterwards to act as a push build.
 */
class TestBumperApp : BumperApp() {
  override var pushConfig: PushConfig? = null
}
