package com.histmersion.util.plugins.guard.probe

import com.histmersion.plugin.api.{
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  GazetteerPlace,
  GazetteerRights,
  GazetteerSource,
  Http,
  Licence,
  Plugin,
  Registry,
  Settings
}

final class CatalogueProbe(id: Plugin.Info.Id, mode: CatalogueProbe.Mode) extends Plugin:
  def info: Plugin.Info = Plugin.Info(id, Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      _ <- context.eventCatalogues.add(Registry.Id("fixture-events"), CatalogueProbe.Events(context.http))
      _ <- context.gazetteerSources.add(Registry.Id("fixture-places"), CatalogueProbe.Places(context.http))
      _ <- mode match
        case CatalogueProbe.Mode.Register   => Right(())
        case CatalogueProbe.Mode.Fail       => Left(Plugin.Failure.NotFound)
        case CatalogueProbe.Mode.Credential => settings.credential(Settings.Key("vault-key")).map(_ => ())
    yield ()

object CatalogueProbe:
  enum Mode derives CanEqual:
    case Register, Fail, Credential

  final class Events(retained: Http^) extends EventCatalogue:
    def title: EventCatalogue.Title = EventCatalogue.Title("Fixture")
    def licence: Licence = Licence("CC0-1.0")
    def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted")
    def home: EventCatalogue.Home = EventCatalogue.Home("https://api.zq.example/events")
    def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = Vector(EventCatalogue.ReadPart("one"))
    def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
      retained.get(Http.Url("https://api.zq.example/events"), Vector.empty).map(_ => CataloguePage(Vector.empty))

  final class Places(retained: Http^) extends GazetteerSource:
    def title: GazetteerSource.Title = GazetteerSource.Title("Fixture")
    def rights: GazetteerRights = GazetteerRights(Licence("CC0-1.0"), GazetteerRights.Credit("Crafted"))
    def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] =
      retained.get(Http.Url("https://api.zq.example/places"), Vector.empty).map(_ => Vector.empty)
