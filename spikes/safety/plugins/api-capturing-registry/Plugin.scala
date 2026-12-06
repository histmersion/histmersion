package com.histmersion.plugin.api

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

trait Plugin:
  def info: Plugin.Info

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit]

@scala.caps.assumeSafe
object Plugin:
  trait Value[A] extends Newtype[A, Pure]:
    final def of(raw: A): T = carry(raw)

    extension (value: T) final def plain: A = unwrap(value)

  final case class Info(id: Info.Id, version: Info.Version, spi: Spi) derives CanEqual

  object Info:
    type Id = Id.T
    object Id extends Value[String]

    type Version = Version.T
    object Version extends Value[String]

  type Spi = Spi.T
  object Spi extends Value[Int]:
    def current: Spi = Spi(2)

  trait Context extends SharedCapability:
    def log: Log
    def http: Http
    def files: Files
    def processes: Processes
    def secretVaults: Registry[SecretVault]
    def sourceFetchers: Registry[SourceFetcher]

  enum Failure derives CanEqual:
    case Unreachable

    case RateLimited(retryAfter: Option[Failure.Seconds])

    case Refused(reason: Failure.Reason)

    case NotFound

    case Invalid(field: Failure.Field)

    case Broken(kind: Failure.Breakage)

  object Failure:
    type Seconds = Seconds.T
    object Seconds extends Value[Long]

    type Reason = Reason.T
    object Reason extends Value[String]

    type Field = Field.T
    object Field extends Value[String]

    enum Breakage derives CanEqual:
      case Garbled

      case Ungranted

      case Internal
