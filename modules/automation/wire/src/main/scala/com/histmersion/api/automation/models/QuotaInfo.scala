package com.histmersion
package api.automation.models

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

final case class QuotaInfo(
    plans: Vector[QuotaInfo.PoolStatus],
    fallthrough: Vector[QuotaInfo.RoleFallthrough],
    metered: Vector[ModelsInfo.AllowanceStatus],
    cooldowns: Vector[QuotaInfo.Cooldown]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object QuotaInfo:
  type Pool = Pool.T
  object Pool extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Floors = Floors.T
  object Floors extends Newtype[String, Pure]

  type Percent = Percent.T
  object Percent extends Newtype[BigDecimal, Pure]:
    private[models] def text(percent: Percent): String = unwrap(percent).bigDecimal.stripTrailingZeros.toPlainString

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  enum Held derives CanEqual:
    case Held, Free

  enum Usable derives CanEqual:
    case Usable, Blocked

  enum Staleness derives CanEqual:
    case Fresh, Stale

  enum Login derives CanEqual:
    case Present, Missing, Unknown

  @encodedName("PlanWindowStatus")
  final case class WindowStatus(
      limit: Kind,
      kind: Kind,
      usedPct: Percent,
      leftPct: Percent,
      floor: Count,
      usable: Usable,
      staleness: Staleness,
      resetsAt: Option[ModelsInfo.At],
      observedAt: ModelsInfo.At,
      source: Source,
      why: Option[ModelsInfo.Why]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("PlanPoolStatus")
  final case class PoolStatus(
      pool: Pool,
      title: Title,
      floors: Floors,
      floorsSource: ModelsInfo.Source,
      held: Held,
      usable: Usable,
      reasons: Vector[ModelsInfo.Why],
      until: Option[ModelsInfo.At],
      login: Login,
      windows: Vector[WindowStatus],
      refreshesToday: Count,
      lastRefresh: Option[ModelsInfo.Why]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object PoolStatus:
    def markdown(status: PoolStatus): Markdown = Markdown.lines(lines(status))

    private[models] def lines(status: PoolStatus): Vector[String] =
      val state =
        if status.usable == Usable.Usable then "usable"
        else s"blocked${status.until.fold("")(at => s" until ${at.shown}")}"
      val held = if status.held == Held.Held then ", held" else ""
      Vector(
        s"### ${status.title.shown} (`${status.pool.shown}`): $state$held",
        s"floors ${status.floors.shown} (${
            if status.floorsSource == ModelsInfo.Source.Saved then "saved" else "config"
          }), " +
          s"refreshes today ${status.refreshesToday.shown}"
      ) ++ status.reasons.map(why => s"- ${why.shown}") ++ status.windows.map { window =>
        val stale = if window.staleness == Staleness.Stale then ", stale" else ""
        s"- ${window.limit.shown}/${window.kind.shown}: ${Percent.text(window.leftPct)}% left, floor ${window.floor.shown}%$stale"
      }

  @encodedName("PlanRoleFallthrough")
  final case class RoleFallthrough(
      role: ModelsInfo.Role,
      fallthrough: ModelsInfo.Fallthrough,
      source: ModelsInfo.Source
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ModelCooldown")
  final case class Cooldown(model: ModelsInfo.Model, until: ModelsInfo.At, reason: ModelsInfo.Why)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Cooldown:
    private[models] def line(cooldown: Cooldown): String =
      s"- `${cooldown.model.shown}` — ${cooldown.reason.shown}; skipped until ${cooldown.until.shown} " +
        "unless a reading of its plan taken since says it is usable (`histmersion agent quota refresh <pool>`)"

  @encodedName("PlanRefreshed")
  final case class Refreshed(pool: Pool, outcome: ModelsInfo.Why) derives KindlingsJsonValueCodec, KindlingsSchema

  object Refreshed:
    def markdown(refreshed: Vector[Refreshed]): Markdown =
      Markdown.lines(refreshed.map(each => s"- `${each.pool.shown}`: ${each.outcome.shown}"))

  def markdown(info: QuotaInfo): Markdown =
    Markdown.lines(
      info.plans.flatMap(status => PoolStatus.lines(status) :+ "") ++
        (if info.cooldowns.isEmpty then Vector.empty
         else Vector("### Cooling down") ++ info.cooldowns.map(Cooldown.line) :+ "") ++
        Vector("### Fallthrough to a paid key") ++
        info.fallthrough.map(role =>
          s"- ${role.role.shown}: ${if role.fallthrough == ModelsInfo.Fallthrough.Allowed then "on" else "off"}"
        ) ++
        Vector("", "### Metered allowances") ++
        (if info.metered.isEmpty then Vector("_No allowances._") else info.metered.map(ModelsInfo.AllowanceStatus.line))
    )

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("PlanPoolSet")
    final case class PoolSet(hold: Option[Held], floors: Option[Floors])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("PlanFallthroughSet")
    final case class FallthroughSet(fallthrough: ModelsInfo.Fallthrough)
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("PlanRefresh")
    final case class Refresh(pool: Option[Pool]) derives KindlingsJsonValueCodec, KindlingsSchema

  export Asked.{FallthroughSet, PoolSet, Refresh}
