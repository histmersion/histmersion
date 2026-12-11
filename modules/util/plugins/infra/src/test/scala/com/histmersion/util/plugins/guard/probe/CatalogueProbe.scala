package com.histmersion
package util.plugins.guard.probe

import plugin.api.{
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

final class CatalogueProbe(
    id: Plugin.Info.Id,
    mode: CatalogueProbe.Mode,
    catalogue: Registry.Id = Registry.Id("fixture-events"),
    gazetteer: Registry.Id = Registry.Id("fixture-places")
) extends Plugin:
  def info: Plugin.Info = Plugin.Info(id, Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      _ <- context.eventCatalogues.add(catalogue, CatalogueProbe.Events(context.http, context.eventCatalogues, mode))
      _ <- context.gazetteerSources.add(gazetteer, CatalogueProbe.Places(context.http, context.gazetteerSources, mode))
      _ <- mode match
        case CatalogueProbe.Mode.Register | CatalogueProbe.Mode.Late => Right(())
        case CatalogueProbe.Mode.Fail                                => Left(Plugin.Failure.NotFound)
        case CatalogueProbe.Mode.Credential => settings.credential(Settings.Key("vault-key")).map(_ => ())
    yield ()

object CatalogueProbe:
  enum Mode derives CanEqual:
    case Register, Fail, Credential, Late

  final class Events(retained: Http^, registry: Registry[EventCatalogue]^, mode: Mode) extends EventCatalogue:
    def title: EventCatalogue.Title = EventCatalogue.Title("Fixture")
    def licence: Licence = Licence("CC0-1.0")
    def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted")
    def home: EventCatalogue.Home = EventCatalogue.Home("https://api.zq.example/events")
    def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = Vector(EventCatalogue.ReadPart("one"))
    def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
      val added = if mode == Mode.Late then registry.add(Registry.Id("late-events"), EmptyEvents()) else Right(())
      added.flatMap(_ =>
        retained.get(Http.Url("https://api.zq.example/events"), Vector.empty).map(_ => CataloguePage(Vector.empty))
      )

  final class Places(retained: Http^, registry: Registry[GazetteerSource]^, mode: Mode) extends GazetteerSource:
    def title: GazetteerSource.Title = GazetteerSource.Title("Fixture")
    def rights: GazetteerRights = GazetteerRights(Licence("CC0-1.0"), GazetteerRights.Credit("Crafted"))
    def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] =
      val added = if mode == Mode.Late then registry.add(Registry.Id("late-places"), EmptyPlaces()) else Right(())
      added.flatMap(_ => retained.get(Http.Url("https://api.zq.example/places"), Vector.empty).map(_ => Vector.empty))

  final class EmptyEvents extends EventCatalogue:
    def title: EventCatalogue.Title = EventCatalogue.Title("Late")
    def licence: Licence = Licence("CC0-1.0")
    def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted")
    def home: EventCatalogue.Home = EventCatalogue.Home("https://api.zq.example/events")
    def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = Vector.empty
    def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
      Right(CataloguePage(Vector.empty))

  final class EmptyPlaces extends GazetteerSource:
    def title: GazetteerSource.Title = GazetteerSource.Title("Late")
    def rights: GazetteerRights = GazetteerRights(Licence("CC0-1.0"), GazetteerRights.Credit("Crafted"))
    def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] = Right(Vector.empty)
