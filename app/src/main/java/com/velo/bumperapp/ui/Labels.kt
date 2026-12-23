package com.velo.bumperapp.ui

import android.content.Context
import androidx.annotation.StringRes
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water

/** The string resources the model's values are shown with. */
object Labels {
  @StringRes
  fun of(activity: Activity) =
      when (activity) {
        Activity.CLEANING -> R.string.activity_cleaning
        Activity.PAUSED -> R.string.activity_paused
        Activity.RETURNING -> R.string.activity_returning
        Activity.CHARGING -> R.string.activity_charging
        Activity.DOCKED -> R.string.activity_docked
        Activity.IDLE -> R.string.activity_idle
        Activity.UNKNOWN -> R.string.activity_unknown
      }

  @StringRes
  fun of(suction: Suction) =
      when (suction) {
        Suction.OFF -> R.string.suction_off
        Suction.QUIET -> R.string.suction_quiet
        Suction.STANDARD -> R.string.suction_standard
        Suction.MAX -> R.string.suction_max
        Suction.MAX_PLUS -> R.string.suction_max_plus
      }

  @StringRes
  fun of(water: Water) =
      when (water) {
        Water.OFF -> R.string.water_off
        Water.LOW -> R.string.water_low
        Water.MEDIUM -> R.string.water_medium
        Water.HIGH -> R.string.water_high
        Water.ULTRA -> R.string.water_ultra
      }

  @StringRes
  fun of(mode: CleanMode) =
      when (mode) {
        CleanMode.SWEEP -> R.string.mode_sweep
        CleanMode.MOP -> R.string.mode_mop
        CleanMode.SWEEP_AND_MOP -> R.string.mode_sweep_and_mop
      }

  @StringRes
  fun of(type: ConsumableType) =
      when (type) {
        ConsumableType.MAIN_BRUSH -> R.string.consumable_main_brush
        ConsumableType.SIDE_BRUSH -> R.string.consumable_side_brush
        ConsumableType.FILTER -> R.string.consumable_filter
        ConsumableType.UNIT_CARE -> R.string.consumable_unit_care
        ConsumableType.FRAGRANCE -> R.string.consumable_fragrance
      }

  fun cleanType(context: Context, type: String): String =
      when (type) {
        "auto" -> context.getString(R.string.clean_type_auto)
        "spotArea" -> context.getString(R.string.clean_type_rooms)
        "customArea" -> context.getString(R.string.clean_type_zone)
        "spot" -> context.getString(R.string.clean_type_spot)
        else -> type
      }

  fun of(context: Context, reason: Reason): String =
      when (reason) {
        Reason.Unauthorized -> context.getString(R.string.error_unauthorized)
        is Reason.Unreachable -> context.getString(R.string.error_unreachable, reason.detail)
        is Reason.Http -> context.getString(R.string.error_http, reason.status)
        is Reason.BadResponse -> context.getString(R.string.error_bad_response, reason.detail)
        is Reason.Robot -> context.getString(R.string.error_robot, reason.command, reason.detail)
        Reason.NoMap -> context.getString(R.string.error_no_map)
        Reason.ScheduleGone -> context.getString(R.string.error_schedule_gone)
        Reason.BadLogin -> context.getString(R.string.error_bad_login)
        Reason.Busy -> context.getString(R.string.error_busy)
        Reason.Unsupported -> context.getString(R.string.error_unsupported)
        is Reason.Changed -> context.getString(R.string.error_changed)
        is Reason.Throttled -> context.getString(R.string.error_throttled, reason.seconds)
        Reason.TokenUnreadable -> context.getString(R.string.error_token_unreadable)
      }
}
