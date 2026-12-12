package com.histmersion
package util.plugins.guard.probe

import plugin.api.{EventCatalogue, Http, Plugin, Registry, Settings, SiteTypeRefiner, WikidataId}

final class RefinementProbe(id: Plugin.Info.Id, name: Registry.Id, mode: RefinementProbe.Mode) extends Plugin:
  def info: Plugin.Info = Plugin.Info(id, Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    context.siteTypeRefiners.add(name, RefinementProbe.Refiner(mode)).flatMap { _ =>
      if mode == RefinementProbe.Mode.Fail then Left(Plugin.Failure.NotFound) else Right(())
    }

object RefinementProbe:
  enum Mode derives CanEqual:
    case Register, Fail, Extra, Duplicate

  final class Refiner(mode: Mode) extends SiteTypeRefiner:
    def requestIntervalMs: EventCatalogue.RequestIntervalMs = EventCatalogue.RequestIntervalMs(0)
    def refine(
        sites: Vector[SiteTypeRefiner.Site],
        http: Http^
    ): Either[Plugin.Failure, Vector[SiteTypeRefiner.Result]] =
      val results = sites.map(site => SiteTypeRefiner.Result(site.item, None))
      Right(mode match
        case Mode.Register | Mode.Fail => results
        case Mode.Extra                => results :+ SiteTypeRefiner.Result(WikidataId("Q999"), None)
        case Mode.Duplicate            => results ++ results)
