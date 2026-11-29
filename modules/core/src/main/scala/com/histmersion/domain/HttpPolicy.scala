package com.histmersion
package domain

import java.time.{Instant, ZonedDateTime}
import java.time.format.DateTimeFormatter
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@movesTo(FeaturePlace.LibraryAcquisition)
object HttpPolicy:
  type MaxRetries = MaxRetries.T
  object MaxRetries extends Newtype[Int, Pure]
  type MaxRetryAfterSeconds = MaxRetryAfterSeconds.T
  object MaxRetryAfterSeconds extends Newtype[Int, Pure]
  type OsName = OsName.T
  object OsName extends Newtype[String, Pure]
  type PemCertificate = PemCertificate.T
  object PemCertificate extends Newtype[Array[Byte], Pure]
  type PemText = PemText.T
  object PemText extends Newtype[String, Pure]
  type RetryAfter = RetryAfter.T
  object RetryAfter extends Newtype[String, Pure]
  type SlowDown = SlowDown.T
  object SlowDown extends Newtype[String, Pure]
  type StatusCode = StatusCode.T
  object StatusCode extends Newtype[Int, Pure]
  enum SystemTrust derives CanEqual:
    case System, Bundled
  object SystemTrust extends TwoCases[SystemTrust]:
    extension (systemTrust: SystemTrust) def systemTrust: Boolean = systemTrust == System
  type UserAgent = UserAgent.T
  object UserAgent extends Newtype[String, Pure]

  type Attempt = Attempt.T
  object Attempt extends Newtype[Int, Pure]

  enum Step:
    case Accept
    case Wait(ms: Step.Wait.Ms, why: Rationale)
    case GiveUp(why: Rationale)

  enum Rationale:
    case SlowDownStatus(code: StatusCode)

    case SlowedDown(word: SlowDown)

    case Retried(why: Rationale, retries: MaxRetries)

    case WaitTooLong(why: Rationale, asked: Step.Wait.Ms)

    case Failed(code: StatusCode)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def said: String = this match
      case SlowDownStatus(code)    => s"HTTP $code"
      case SlowedDown(word)        => s"$word"
      case Retried(why, retries)   => s"${why.said} after $retries retries"
      case WaitTooLong(why, asked) => s"${why.said}: asked to wait ${asked.seconds} s"
      case Failed(code)            => s"HTTP $code"

  object Step:
    object Wait:
      type Ms = Ms.T
      object Ms extends Newtype[Long, Pure]:
        extension (ms: Ms) def seconds: Long = ms.value / 1000L

  val Throttled: Set[StatusCode] = Set(StatusCode(429), StatusCode(502), StatusCode(503), StatusCode(504))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def userAgent(configured: UserAgent, fallback: UserAgent = UserAgent("Histmersion")): UserAgent =
    val cleaned = Option(configured.value)
      .getOrElse("")
      .replaceAll("""\(\s*mailto:[^)]*\)""", "")
      .split("\\s+")
      .filterNot(_.contains("@"))
      .mkString(" ")
      .trim
    if cleaned.isEmpty then fallback else UserAgent(cleaned)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def backoffMs(attempt: Attempt): Step.Wait.Ms = Step.Wait.Ms((1L << attempt.value.max(0).min(10)) * 1000L)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def retryAfterMs(v: Option[RetryAfter], now: Instant): Option[Step.Wait.Ms] =
    v.map(_.value.trim)
      .filter(_.nonEmpty)
      .flatMap { s =>
        s.toLongOption
          .map(_ * 1000L)
          .orElse(
            scala.util
              .Try(ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant)
              .toOption
              .map(t => (t.toEpochMilli - now.toEpochMilli).max(0L))
          )
      }
      .map(Step.Wait.Ms(_))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def decide(
      code: StatusCode,
      retryAfter: Option[RetryAfter],
      attempt: Attempt,
      maxRetries: MaxRetries,
      maxRetryAfterSeconds: MaxRetryAfterSeconds,
      now: Instant,
      slowDown: Option[SlowDown] = None
  ): Step =
    if Throttled(code) || slowDown.isDefined then
      val why = slowDown.fold(Rationale.SlowDownStatus(code))(Rationale.SlowedDown(_))
      val wait = retryAfterMs(retryAfter, now).getOrElse(backoffMs(attempt)).value.max(0L)
      if attempt.value >= maxRetries.value then Step.GiveUp(Rationale.Retried(why, maxRetries))
      else if wait > maxRetryAfterSeconds.value.toLong * 1000L then
        Step.GiveUp(Rationale.WaitTooLong(why, Step.Wait.Ms(wait)))
      else Step.Wait(Step.Wait.Ms(wait), why)
    else if code.value >= 400 then Step.GiveUp(Rationale.Failed(code))
    else Step.Accept

  enum Trust derives CanEqual:
    case Jdk

    /** macOS keychains, exported as PEM by `security find-certificate -a -p <keychain>` (the JDK's `KeychainStore-ROOT`
      * reads the same roots, but through a JNI library the native image lacks).
      */
    case Keychains(paths: List[Trust.Keychains.Paths])

    case Bundle(paths: List[Trust.Bundle.Paths])

    case PemFile(path: Trust.PemFile.Path)

  object Trust:
    object Keychains:
      type Paths = Paths.T
      object Paths extends Newtype[String, Pure]
    object Bundle:
      type Paths = Paths.T
      object Paths extends Newtype[String, Pure]
    object PemFile:
      type Path = Path.T
      object Path extends Newtype[String, Pure]

  val MacKeychains: List[Trust.Keychains.Paths] =
    List(
      Trust.Keychains.Paths("/System/Library/Keychains/SystemRootCertificates.keychain"),
      Trust.Keychains.Paths("/Library/Keychains/System.keychain")
    )

  val LinuxBundles: List[Trust.Bundle.Paths] =
    List(
      Trust.Bundle.Paths("/etc/ssl/certs/ca-certificates.crt"),
      Trust.Bundle.Paths("/etc/pki/tls/certs/ca-bundle.crt"),
      Trust.Bundle.Paths("/etc/ssl/cert.pem")
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def trust(systemTrust: SystemTrust, extraCaFile: Option[Trust.PemFile.Path], osName: OsName): List[Trust] =
    val mac = osName.value.toLowerCase(java.util.Locale.ROOT).contains("mac")
    val system =
      Option.when(systemTrust.systemTrust)(if mac then Trust.Keychains(MacKeychains) else Trust.Bundle(LinuxBundles))
    Trust.Jdk :: system.toList ++ extraCaFile.map(Trust.PemFile(_)).toList

  private val PemCert =
    """(?s)-----BEGIN (?:TRUSTED |X509 )?CERTIFICATE-----(.*?)-----END (?:TRUSTED |X509 )?CERTIFICATE-----""".r

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pemCertificates(text: PemText): List[PemCertificate] =
    PemCert.findAllMatchIn(Option(text.value).getOrElse("")).toList.flatMap { m =>
      scala.util
        .Try(java.util.Base64.getMimeDecoder.decode(m.group(1).replaceAll("\\s+", "")))
        .toOption
        .filter(_.nonEmpty)
        .map(PemCertificate(_))
    }
