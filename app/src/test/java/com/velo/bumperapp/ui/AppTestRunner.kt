package com.velo.bumperapp.ui

import org.junit.runners.model.FrameworkMethod
import org.robolectric.RobolectricTestRunner
import org.robolectric.internal.bytecode.InstrumentationConfiguration

/**
 * Robolectric with the app's own XZ: the Android jar bundles an older `org.tukaani.xz` that would
 * otherwise shadow the one the APK ships.
 */
class AppTestRunner(test: Class<*>) : RobolectricTestRunner(test) {
  override fun createClassLoaderConfig(method: FrameworkMethod): InstrumentationConfiguration =
      InstrumentationConfiguration.Builder(super.createClassLoaderConfig(method))
          .doNotAcquirePackage("org.tukaani.")
          .build()
}
