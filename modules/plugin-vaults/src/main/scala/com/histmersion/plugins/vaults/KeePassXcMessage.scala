package com.histmersion
package plugins.vaults

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}

@atBoundary(BoundaryKind.Process, "reads KeePassXC's stderr into a message")
enum KeePassXcMessage:

  case InvalidCredentials

  case NoEntry

  case NotTouched

  case KeyAbsent

  case ChallengeResponseFailed

  case Other

object KeePassXcMessage:

  type Stderr = Stderr.T
  object Stderr extends Newtype[String, Pure]:
    extension (s: Stderr)
      def mentionsAny(words: List[String]): Boolean =
        val text = s.value.toLowerCase(java.util.Locale.ROOT)
        words.exists(text.contains)

  private val Credentials = List("invalid credentials", "wrong key", "unable to unlock")
  private val Entry = List("could not find entry")
  private val Touch = List("timed out waiting", "user interaction")
  private val Absent = List(
    "could not find hardware key",
    "could not find interface",
    "please plug it in",
    "please connect it",
    "no yubikey",
    "yubikey not found",
    "no hardware key",
    "no challenge-response key"
  )
  private val Challenge = List(
    "challenge-response",
    "challenge response",
    "slot is not configured",
    "usb error",
    "locked or timed out",
    "hardware key"
  )

  def parse(stderr: Stderr): KeePassXcMessage =
    if stderr.mentionsAny(Credentials) then InvalidCredentials
    else if stderr.mentionsAny(Entry) then NoEntry
    else if stderr.mentionsAny(Touch) then NotTouched
    else if stderr.mentionsAny(Absent) then KeyAbsent
    else if stderr.mentionsAny(Challenge) then ChallengeResponseFailed
    else Other
