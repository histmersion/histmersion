package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.{GazetteerAnswers, GazetteerLoader, GazetteerService}
import domain.catalogue.maptiles.{MapTilesAnswers, MapTileService}
import domain.catalogue.periods.HistoricalPeriod
import domain.catalogue.places.Place
import domain.kernel.problem.Problem
import kernel.boundary.text.Show.shown
import operations.registry.Answers

final class CatalogueAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case problem: HistoricalPeriod.Problem   => CatalogueAnswers.cataloguePeriod(problem)
    case place: Place.Problem                => CatalogueAnswers.cataloguePlace(place)
    case event: Event.Problem                => CatalogueAnswers.catalogueEvent(event)
    case attestation: Attestation.Problem    => CatalogueAnswers.catalogueAttestation(attestation)
    case gazetteer: GazetteerService.Problem => GazetteerAnswers.wire(gazetteer)
    case loader: GazetteerLoader.Problem     => GazetteerAnswers.wire(loader)
    case tile: MapTileService.Problem        => MapTilesAnswers.wire(tile)
    case _                                   => lower.wire(problem)

object CatalogueAnswers:
  def apply(): CatalogueAnswers = new CatalogueAnswers(AgentsAnswers())

  import UtilAnswers.entry

  private def catalogueEvent(problem: Event.Problem): WireProblem = problem match
    case Event.Problem.Missing(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no event has this id `${id.shown}`")
      )
    case Event.Problem.UnknownStatus(raw, known) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownStatus"),
        UtilAnswers.text(
          s"unknown status value '${raw.shown}' (one of: ${known.map(_.shown).mkString(", ")})"
        )
      )
    case Event.Problem.MalformedYear(raw) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedYear"),
        UtilAnswers.text(s"${raw.shown} is no historical year")
      )
    case Event.Problem.MalformedGeometry =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedGeometry"),
        UtilAnswers.text("the event geometry is not readable GeoJSON")
      )
    case Event.Problem.UnknownScale(raw, known) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownScale"),
        UtilAnswers.text(s"unknown event scale '${raw.shown}' (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Event.Problem.AlreadyExists(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("AlreadyExists"),
        UtilAnswers.text(s"an event already has the id `${id.shown}`")
      )
    case Event.Problem.Aliased(id, current) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("Aliased"),
        UtilAnswers.text(s"`${id.shown}` is an old id of `${current.shown}`")
      )
    case Event.Problem.UnknownPlace(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownPlace"),
        UtilAnswers.text(s"no place has this id `${id.shown}`")
      )
    case Event.Problem.UnknownEvent(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownEvent"),
        UtilAnswers.text(s"no event has this id `${id.shown}` to refer to")
      )
    case Event.Problem.DuplicateDating(citekey) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("DuplicateDating"),
        UtilAnswers.text(s"two datings by `${citekey.shown}`: an event has one dating per source")
      )
    case Event.Problem.DuplicateEdge(src, dst, kind) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("DuplicateEdge"),
        UtilAnswers.text(s"the edge `${src.shown}` ${kind.shown} `${dst.shown}` is given twice")
      )
    case Event.Problem.DuplicateParticipant(actor, role) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("DuplicateParticipant"),
        UtilAnswers.text(s"the participant ${actor.shown} as ${role.shown} is given twice")
      )
    case Event.Problem.MalformedWikidata(raw) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedWikidata"),
        UtilAnswers.text(s"${raw.shown} is not a Wikidata item id (Q1234; \"\" clears it)")
      )
    case Event.Problem.PartialPoint =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("PartialPoint"),
        UtilAnswers.text("lat and lon go together")
      )
    case Event.Problem.GeometryAndPoint =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("GeometryAndPoint"),
        UtilAnswers.text("give the geometry or a point as lat/lon, not both")
      )
    case Event.Problem.MalformedArea(raw) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("MalformedArea"),
        UtilAnswers.text(s"${raw.shown} is not a box: minLon,minLat,maxLon,maxLat")
      )
    case Event.Problem.UnknownCatalogue(id, known) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("UnknownCatalogue"),
        UtilAnswers.text(
          s"no event catalogue is called `${id.shown}` (one of: ${known.map(_.shown).mkString(", ")})"
        )
      )
    case Event.Problem.CatalogueUnavailable(id) =>
      entry(
        WireProblem.Group("event"),
        WireProblem.Case("CatalogueUnavailable"),
        UtilAnswers.text(
          s"the event catalogue `${id.shown}` cannot be read: no catalogue plugin serves it in this build"
        )
      )

  private def catalogueAttestation(problem: Attestation.Problem): WireProblem = problem match
    case Attestation.Problem.Missing(id) =>
      entry(
        WireProblem.Group("attestation"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no attestation has this id `${id.shown}`")
      )
    case Attestation.Problem.UnknownTarget(raw, known) =>
      entry(
        WireProblem.Group("attestation"),
        WireProblem.Case("UnknownTarget"),
        UtilAnswers.text(s"unknown attestation target '${raw.shown}' (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Attestation.Problem.MissingSource(citekey) =>
      entry(
        WireProblem.Group("source"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no source has this citekey `${citekey.shown}`")
      )

  private def cataloguePlace(problem: Place.Problem): WireProblem = problem match
    case Place.Problem.Missing(id) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no place has this id `${id.shown}`")
      )
    case Place.Problem.UnknownPick(raw, known) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("UnknownPick"),
        UtilAnswers.text(s"${raw.shown}: unknown geo pick (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Place.Problem.NotAYear(bound, reason) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NotAYear"),
        UtilAnswers.text(s"the ${bound.shown} bound is no historical year: ${reason.shown}")
      )
    case Place.Problem.MissingField(field) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("MissingField"),
        UtilAnswers.text(s"missing field: ${field.shown}")
      )
    case Place.Problem.UnknownKind(raw, known) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("UnknownKind"),
        UtilAnswers.text(s"${raw.shown}: unknown kind (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Place.Problem.MalformedId(raw) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("MalformedId"),
        UtilAnswers.text(
          s"${raw.shown}: not a place id (lowercase letters, digits, '_', '.', '-', starting with a letter or digit)"
        )
      )
    case Place.Problem.PointOutOfRange(lat, lon) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("PointOutOfRange"),
        UtilAnswers.text(
          s"the point (${lat.shown}, ${lon.shown}) is out of range: lat in [-90, 90], lon in [-180, 180]"
        )
      )
    case Place.Problem.InvertedPeriod(start, end) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("InvertedPeriod"),
        UtilAnswers.text(s"the period starts at ${start.shown} but ends at ${end.shown}")
      )
    case Place.Problem.Claimed(id, clash) =>
      val why = clash match
        case Place.Problem.Clash.Taken           => "a place already has it"
        case Place.Problem.Clash.Removed         => "a place was removed under it"
        case Place.Problem.Clash.OldKeyOf(owner) => s"it is an old id of `${owner.shown}`"
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Claimed"),
        UtilAnswers.text(s"the id `${id.shown}` is claimed: $why")
      )
    case Place.Problem.AlreadyExists(id) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("AlreadyExists"),
        UtilAnswers.text(s"a place already has the id `${id.shown}`")
      )
    case Place.Problem.Aliased(id, aliasOf) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Aliased"),
        UtilAnswers.text(s"`${id.shown}` is an old id of `${aliasOf.shown}`")
      )
    case Place.Problem.MissingName(id, label, name, lang, langs) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("MissingName"),
        UtilAnswers.text(
          s"`${label.shown}` (`${id.shown}`) has no name `${name.shown}` (${lang.fold("")(_.shown)})" +
            (if langs.isEmpty then ""
             else s"; it has it in: ${langs.map(_.fold("")(_.shown)).mkString(", ")}")
        )
      )
    case Place.Problem.NameByHand(name, id, label) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NameByHand"),
        UtilAnswers.text(
          s"`${name.shown}` on `${label.shown}` (`${id.shown}`) came from an import, not from a hand: no hand removes it"
        )
      )
    case Place.Problem.PointOnly(id, label) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("PointOnly"),
        UtilAnswers.text(s"`${label.shown}` (`${id.shown}`) has a shape, and a point override replaces only a point")
      )
    case Place.Problem.Referred(id, label, refs) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Referred"),
        UtilAnswers.text(
          s"`${label.shown}` (`${id.shown}`) is still referred to by " +
            refs.map(r => s"${r.what.shown} (${r.count.shown})").mkString(", ")
        )
      )
    case Place.Problem.NoOverride(id, label) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NoOverride"),
        UtilAnswers.text(s"`${label.shown}` (`${id.shown}`) has no override set by hand")
      )
    case Place.Problem.Inconsistent(fields) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Inconsistent"),
        UtilAnswers.text(s"inconsistent: ${fields.map(_.shown).mkString(", ")}")
      )
    case Place.Problem.TooLong(field, length, max) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("TooLong"),
        UtilAnswers.text(s"${field.shown} is ${length.shown} characters, at most ${max.shown}")
      )
    case Place.Problem.BadLang(raw) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("BadLang"),
        UtilAnswers.text(s"${raw.shown}: not a language tag (e.g. en, grc, la, pl, sr-latn)")
      )

  private def cataloguePeriod(problem: HistoricalPeriod.Problem): WireProblem = problem match
    case HistoricalPeriod.Problem.Unbounded(id) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Unbounded"),
        UtilAnswers.text(s"period `${id.shown}` has open bounds that the finite period API cannot represent")
      )
    case HistoricalPeriod.Problem.Missing(id) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no period has this id `${id.shown}`")
      )
    case HistoricalPeriod.Problem.Orphaned(id, parent) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Orphaned"),
        UtilAnswers.text(s"period `${id.shown}` names `${parent.shown}` as its parent, but no such period is stored")
      )
    case HistoricalPeriod.Problem.UnknownSource =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("UnknownSource"),
        WireProblem.Text("the period source is unknown (available: periodo)")
      )
    case HistoricalPeriod.Problem.UnreadableJson(detail) =>
      entry(WireProblem.Group("period"), WireProblem.Case("UnreadableJson"), UtilAnswers.text(detail.shown))
    case HistoricalPeriod.Problem.UnknownPreset(region) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("UnknownPreset"),
        UtilAnswers.text(s"unknown timeline preset `${region.shown}`")
      )
    case HistoricalPeriod.Problem.NotAYear(bound, reason) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("NotAYear"),
        UtilAnswers.text(s"the ${bound.shown} search bound is no historical year: ${reason.shown}")
      )
    case HistoricalPeriod.Problem.NoCollection(collections, detail) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("NoCollection"),
        UtilAnswers.text(
          s"no PeriodO collection ${collections.map(_.shown).mkString(", ")} in the dump: ${detail.shown}"
        )
      )
