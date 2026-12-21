package com.velo.bumperapp.bumper

/** A failed call to the Bumper server or the robot behind it. */
class BumperException(val reason: Reason, cause: Throwable? = null) :
    Exception(reason.toString(), cause) {

  /** Why the call failed. */
  sealed interface Reason {
    /** The server wants other basic-auth credentials. */
    data object Unauthorized : Reason

    /** The server could not be reached. */
    data class Unreachable(val detail: String) : Reason

    /** The server answered with an HTTP error. */
    data class Http(val status: Int) : Reason

    /** The server answered something that is not the expected JSON. */
    data class BadResponse(val detail: String) : Reason

    /** The robot refused or did not answer the command. */
    data class Robot(val command: String, val detail: String) : Reason

    /** The robot has no map yet, so it can't store a schedule. */
    data object NoMap : Reason

    /** The schedule was deleted since the app read it. */
    data object ScheduleGone : Reason

    /** The hub is answering another call to the same robot; try again. */
    data object Busy : Reason

    /** The robot doesn't have this feature. */
    data object Unsupported : Reason

    /** The robot's list changed since the app read it; it was read again. */
    data class Changed(val detail: String) : Reason

    /** The hub turned down the username or password typed for its LAN address. */
    data object BadLogin : Reason

    /** Too many failed logins from this phone; the hub takes the next one after [seconds]. */
    data class Throttled(val seconds: Int) : Reason

    /** The Keystore couldn't open the stored hub token this time; it is kept for the next start. */
    data object TokenUnreadable : Reason
  }
}
