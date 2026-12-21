package com.velo.bumperapp.push

import android.content.Context
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device

/** Readable text for the error codes a robot reports; the codes follow Bumper's error table. */
object RobotErrors {
  private val texts =
      mapOf(
          101 to R.string.robot_error_101,
          102 to R.string.robot_error_102,
          103 to R.string.robot_error_103,
          104 to R.string.robot_error_104,
          105 to R.string.robot_error_105,
          106 to R.string.robot_error_106,
          107 to R.string.robot_error_107,
          108 to R.string.robot_error_108,
          109 to R.string.robot_error_109,
          110 to R.string.robot_error_110,
          111 to R.string.robot_error_111,
          112 to R.string.robot_error_112,
          113 to R.string.robot_error_113,
          114 to R.string.robot_error_114,
          115 to R.string.robot_error_115,
          116 to R.string.robot_error_116,
          117 to R.string.robot_error_117,
          118 to R.string.robot_error_118,
          119 to R.string.robot_error_119,
          120 to R.string.robot_error_120,
          121 to R.string.robot_error_121,
          201 to R.string.robot_error_201,
          202 to R.string.robot_error_202,
          203 to R.string.robot_error_203,
          204 to R.string.robot_error_204,
          310 to R.string.robot_error_310,
          311 to R.string.robot_error_311,
          312 to R.string.robot_error_312,
          313 to R.string.robot_error_313,
          520 to R.string.robot_error_520,
      )

  fun of(context: Context, code: Int, kind: String = Device.ECOVACS): String =
      texts[code]?.takeIf { kind == Device.ECOVACS }?.let(context::getString)
          ?: context.getString(R.string.robot_error_other, code)
}

/** What a robot list said about a robot, kept for its pushes. */
data class KnownRobot(val name: String, val kind: String)
