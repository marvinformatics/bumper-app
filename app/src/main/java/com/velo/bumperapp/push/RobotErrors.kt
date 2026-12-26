package com.velo.bumperapp.push

import android.content.Context
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device

/** Error names: ECOVACS codes from Bumper's table, ROIDMI faults from its public MIoT spec. */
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

  private val roidmi =
      mapOf(
          1 to R.string.roidmi_error_1,
          2 to R.string.roidmi_error_2,
          3 to R.string.roidmi_error_3,
          4 to R.string.roidmi_error_4,
          5 to R.string.roidmi_error_5,
          6 to R.string.roidmi_error_6,
          7 to R.string.roidmi_error_7,
          8 to R.string.roidmi_error_8,
          9 to R.string.roidmi_error_9,
          10 to R.string.roidmi_error_10,
          11 to R.string.roidmi_error_11,
          12 to R.string.roidmi_error_12,
          13 to R.string.roidmi_error_13,
          14 to R.string.roidmi_error_14,
          15 to R.string.roidmi_error_15,
          16 to R.string.roidmi_error_16,
          17 to R.string.roidmi_error_17,
          18 to R.string.roidmi_error_18,
          19 to R.string.roidmi_error_19,
          20 to R.string.roidmi_error_20,
          21 to R.string.roidmi_error_21,
          22 to R.string.roidmi_error_22,
          23 to R.string.roidmi_error_23,
          24 to R.string.roidmi_error_24,
          25 to R.string.roidmi_error_25,
      )

  private fun table(kind: String) =
      when (kind) {
        Device.ECOVACS -> texts
        Device.ROIDMI -> roidmi
        else -> emptyMap()
      }

  fun named(kind: String): Set<Int> = table(kind).keys

  fun of(context: Context, code: Int, kind: String = Device.ECOVACS): String =
      table(kind)[code]?.let(context::getString)
          ?: context.getString(R.string.robot_error_other, code)
}

/** What a robot list said about a robot, kept for its pushes. */
data class KnownRobot(val name: String, val kind: String)
