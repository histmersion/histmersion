package com.histmersion
package api.automation.models

import api.kernel.Markdown
import api.kernel.contribution.PluginStanding
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

final case class ModelsInfo(
    roles: Vector[ModelsInfo.RoleChain],
    allowances: Vector[ModelsInfo.AllowanceStatus],
    pipelines: Vector[ModelsInfo.Pipeline],
    maxConcurrentRuns: Option[ModelsInfo.Runs]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object ModelsInfo:
  type Pipeline = Pipeline.T
  object Pipeline extends Newtype[String, Pure]

  type Runs = Runs.T
  object Runs extends Newtype[Int, Pure]

  type Role = Role.T
  object Role extends Newtype[String, Pure]

  type Model = Model.T
  object Model extends Newtype[String, Pure]

  type Why = Why.T
  object Why extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Target = Target.T
  object Target extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[String, Pure]

  type Reserve = Reserve.T
  object Reserve extends Newtype[Int, Pure]

  enum Source derives CanEqual:
    case Config, Saved

  enum Standing derives CanEqual:
    case Usable, Unready, Unavailable, Exhausted

  enum Fallthrough derives CanEqual:
    case Allowed, Refused

  enum Readable derives CanEqual:
    case Readable, Unreadable

  @encodedName("ModelChainEntry")
  final case class ChainEntry(
      model: Model,
      standing: Standing,
      why: Vector[Why],
      freesAt: Option[At],
      plugin: PluginStanding
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ModelRoleChain")
  final case class RoleChain(
      role: Role,
      source: Source,
      models: Vector[ChainEntry],
      active: Option[Model],
      fallthrough: Fallthrough,
      fallthroughSource: Source,
      problems: Vector[Why]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object RoleChain:
    def markdown(chain: RoleChain): Markdown = Markdown.lines(lines(chain))

    private[models] def lines(chain: RoleChain): Vector[String] =
      val active = chain.active.fold("none usable")(model => s"`${model.shown}`")
      Vector(
        s"### ${chain.role.shown} (${word(chain.source)}): $active",
        s"fallthrough to a paid key: ${if chain.fallthrough == Fallthrough.Allowed then "on" else "off"}"
      ) ++ chain.problems.map(why => s"- ${why.shown}") ++ chain.models.map { entry =>
        val frees = entry.freesAt.fold("")(at => s", frees at ${at.shown}")
        val why = if entry.why.isEmpty then "" else s" — ${entry.why.map(_.shown).mkString("; ")}"
        val provider = entry.plugin match
          case PluginStanding.Installed(_)                           => ""
          case PluginStanding.Known(_) | PluginStanding.NotInstalled => s" — provider${entry.plugin.note}"
        s"- `${entry.model.shown}`: ${standing(entry.standing)}$frees$why$provider"
      }

  type Amount = Amount.T
  object Amount extends Newtype[BigDecimal, Pure]:
    private[models] def written(amount: Amount): String = unwrap(amount).bigDecimal.stripTrailingZeros.toPlainString

  enum Usability derives CanEqual:
    case Usable, Unusable

  @encodedName("ModelLimitUse")
  final case class LimitUse(
      limit: Limit,
      used: Amount,
      remaining: Amount,
      reserve: Amount,
      usable: Usability,
      freesAt: Option[At]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object LimitUse:
    private[models] def line(use: LimitUse): String =
      val reserve = if Amount.written(use.reserve) == "0" then "" else s", reserve ${Amount.written(use.reserve)}"
      val state = use.usable match
        case Usability.Usable   => ""
        case Usability.Unusable =>
          use.freesAt.fold(" — spent, does not free by itself")(at => s" — spent until ${at.shown}")
      s"  - ${use.limit.shown}: ${Amount.written(use.used)} used, ${Amount.written(use.remaining)} left$reserve$state"

  @encodedName("ModelAllowanceStatus")
  final case class AllowanceStatus(
      target: Target,
      source: Source,
      limits: Vector[Limit],
      reservePct: Reserve,
      readable: Readable,
      usage: Vector[LimitUse],
      usable: Option[Usability],
      freesAt: Option[At]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object AllowanceStatus:
    def markdown(status: AllowanceStatus): Markdown = Markdown.lines(lines(status))

    private[models] def line(status: AllowanceStatus): String =
      val limits =
        if status.readable == Readable.Readable then status.limits.map(_.shown).mkString(", ") else "unreadable"
      val state = status.usable match
        case None                     => ""
        case Some(Usability.Usable)   => " — has headroom"
        case Some(Usability.Unusable) =>
          status.freesAt.fold(" — below its reserve, does not free by itself")(at =>
            s" — below its reserve until ${at.shown}"
          )
      s"- `${status.target.shown}` (${word(status.source)}): $limits, reserve ${status.reservePct.shown}%$state"

    private[models] def lines(status: AllowanceStatus): Vector[String] = line(status) +: status.usage.map(LimitUse.line)

  @encodedName("ModelAllowanceRemoved")
  final case class Removed(target: Target, reset: Reset) derives KindlingsJsonValueCodec, KindlingsSchema

  enum Reset derives CanEqual:
    case Removed, Unchanged

  object Removed:
    def markdown(removed: Removed): Markdown =
      Markdown.lines(
        Vector(
          if removed.reset == Reset.Removed then s"Removed the saved allowance of `${removed.target.shown}`."
          else s"`${removed.target.shown}` had no saved allowance."
        )
      )

  def markdown(info: ModelsInfo): Markdown =
    Markdown.lines(
      Vector(
        "pipelines: " + (if info.pipelines.isEmpty then "none" else info.pipelines.map(_.shown).mkString(", ")) +
          info.maxConcurrentRuns.fold("")(most => s"; at most ${most.shown} runs at once (agents.max-concurrent-runs)"),
        ""
      ) ++
        info.roles.flatMap(chain => RoleChain.lines(chain) :+ "") ++
        (if info.allowances.isEmpty then Vector("_No allowances._")
         else Vector("### Allowances") ++ info.allowances.flatMap(AllowanceStatus.lines))
    )

  private def word(source: Source): String = source match
    case Source.Config => "config"
    case Source.Saved  => "saved"

  private def standing(standing: Standing): String = standing match
    case Standing.Usable      => "usable"
    case Standing.Unready     => "not ready"
    case Standing.Unavailable => "unavailable"
    case Standing.Exhausted   => "spent"

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("ModelChainSet")
    final case class ChainSet(models: Vector[Model]) derives KindlingsJsonValueCodec, KindlingsSchema

    @encodedName("ModelAllowanceSet")
    final case class AllowanceSet(target: Target, limits: Vector[Limit], reservePct: Option[Reserve])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

  export Asked.{AllowanceSet, ChainSet}
