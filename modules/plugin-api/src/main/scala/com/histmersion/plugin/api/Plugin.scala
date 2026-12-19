package com.histmersion
package plugin.api

import plugin.api.Value as ApiValue

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The one service a plugin jar provides, listed in `META-INF/services/com.histmersion.plugin.api.Plugin`. The class
  * needs a public constructor without arguments, and constructing it must do nothing: the host builds every plugin it
  * finds, then calls [[register]] only on the enabled ones, once per generation of the plugin set, on one thread.
  */
trait Plugin:
  def info: Plugin.Info

  /** Adds the plugin's contributions to the context's registries. The registries are staged: a `Left`, or anything the
    * host's guard catches, discards all this plugin added in this generation, and the plugin is reported as not
    * registered.
    */
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit]

object Plugin:
  /** The companion of every value of the SPI. A value is never judged here: the host checks what a plugin hands it,
    * when it reads it, and answers `Invalid` naming the field. `of` wraps what a plugin computed at run time (a literal
    * can be written as `Name("literal")` too); `plain` hands the value back to the plugin's own code.
    */
  type Value[A] = ApiValue[A]

  /** A plugin's name and generation. The id names its settings block (`histmersion.plugins.<id>`) and stands for it in
    * logs and reports, `[a-z0-9][a-z0-9-]*`; the host refuses a plugin built against another SPI generation than its
    * own.
    */
  final case class Info(id: Info.Id, version: Info.Version, spi: Spi) derives CanEqual

  object Info:
    type Id = Id.T
    object Id extends Value[String]

    type Version = Version.T
    object Version extends Value[String]

  type Spi = Spi.T
  object Spi extends Value[Int]:
    /** The generation this `plugin-api` defines; a change to its public surface moves it. */
    def current: Spi = Spi(21)

  trait Generation extends SharedCapability

  /** What the host lends a plugin while it registers, attenuated to the plugin's manifest grants: `http` reaches only
    * the hosts the manifest names, `files` only its roots, `processes` only its tools, and a registry the manifest does
    * not name answers every addition with `Broken(Ungranted)`.
    */
  trait Context extends Generation:
    def licences: LicenceReader
    def log: Log^{this}
    def http: Http^{this}
    def files: Files^{this}
    def processes: Processes^{this}
    def secretVaults: (Registry[SecretVault] { val scope: Context.this.type })^{this}
    def sourceFetchers: (Registry[SourceFetcher] { val scope: Context.this.type })^{this}
    def sourceCollections: (Registry[SourceCollection] { val scope: Context.this.type })^{this}
    def eventCatalogues: (Registry[EventCatalogue] { val scope: Context.this.type })^{this}
    def gazetteerSources: (Registry[GazetteerSource] { val scope: Context.this.type })^{this}
    def siteTypeRefiners: (Registry[SiteTypeRefiner] { val scope: Context.this.type })^{this}
    def mediaCollections: (Registry[MediaCollection] { val scope: Context.this.type })^{this}
    def aiProviders: (Registry[AiProvider] { val scope: Context.this.type })^{this}

  /** Why a plugin gives no answer. The host turns each case into its area's problem: a plugin never throws to say it,
    * and an exception, a `null` or a linkage error out of a plugin is the host's guard's to report, not a failure the
    * plugin chose.
    */
  enum Failure derives CanEqual:
    /** The upstream could not be reached at all: no connection, no answer before the host's time ran out. */
    case Unreachable

    /** The upstream asked to slow down; `retryAfter` is what it said, in seconds, when it said anything. */
    case RateLimited(
        retryAfter: Option[Failure.Seconds],
        headers: Map[Http.Header.Name, Http.Header.Value.Text] = Map.empty
    )

    /** A copy or an answer exists but may not be taken: a bot challenge, a lending-only item, a licence. */
    case Refused(reason: Failure.Reason)

    /** The upstream holds nothing for what was asked. */
    case NotFound

    /** A setting or an argument the plugin was given cannot be used; `field` names it as the plugin's settings do. */
    case Invalid(field: Failure.Field)

    /** The plugin cannot do its work for a reason of its own; the host logs the plugin as broken. */
    case Broken(kind: Failure.Breakage)

    case Unreadable(reason: Failure.Reason)

  object Failure:
    type Seconds = Seconds.T
    object Seconds extends Value[Long]

    type Reason = Reason.T
    object Reason extends Value[String]

    type Field = Field.T
    object Field extends Value[String]

    enum Breakage derives CanEqual:
      /** The upstream answered in a shape the plugin cannot read. */
      case Garbled

      /** The host lent no capability the plugin needs: a registry, a file root, a tool it did not declare. */
      case Ungranted

      /** Anything else the plugin judges to be its own defect. */
      case Internal
