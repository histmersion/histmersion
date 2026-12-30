package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.data.{CataloguePlan, CatalogueProtocol}
import domain.catalogue.places.Place
import domain.catalogue.stored.exchange.{CatalogueLine, EventLine, PlaceLine}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Entry, PlanMerge, PlanQuestions, PlanRelabels}
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final private[exchange] case class CatalogueRelations(
    codec: Bundle.Codec,
    places: Vector[PlaceLine],
    events: Vector[EventLine],
    placeIds: Map[Place.Id, Place.Id]
) extends CataloguePlan.Auxiliary.Encoding:
  import CatalogueRelations.*

  private def renamed(id: Place.Id, references: CataloguePlan.Auxiliary.References): Place.Id =
    if references == CataloguePlan.Auxiliary.References.Raw then placeIds.getOrElse(id, id) else id

  def identities(entries: Vector[PlanMerge.Entry]): Either[Problems, Set[Id[Record]]] =
    entries.foldLeft[Either[Problems, Set[Id[Record]]]](Right(Set.empty)) { (done, entry) =>
      for
        found <- done
        row <- localized(entry, Map.empty, CataloguePlan.Auxiliary.References.Resolved)
      yield found ++ row.identities
    }

  def localized(
      entries: Vector[PlanMerge.Entry],
      mapped: Map[Id[Record], Id[Record]],
      references: CataloguePlan.Auxiliary.References
  ): Either[Problems, PlanMerge] =
    entries.foldLeft[Either[Problems, PlanMerge]](Right(PlanMerge.empty)) { (done, entry) =>
      for
        found <- done
        row <- localized(entry, mapped, references)
      yield found.followedBy(
        PlanMerge.empty
          .modify(_.entries)
          .setTo(row.entry.toVector)
          .modify(_.notes)
          .setTo(row.notes)
          .modify(_.omittedAliases)
          .setTo(row.omitted)
      )
    }

  private def localized(
      entry: PlanMerge.Entry,
      mapped: Map[Id[Record], Id[Record]],
      references: CataloguePlan.Auxiliary.References
  ): Either[Problems, Row] =
    def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
    def carried[A: JsonValueCodec](value: A, ids: Set[Id[Record]]): Either[Problems, Row] =
      codec
        .stamped(
          CatalogueProtocol.contribution.carried.find(_.name == entry.name).get,
          Text.payload(writeToString(value)),
          Bundle.File.Lines(1)
        )
        .map(payload => Row(Some(PlanMerge.Entry(entry.name, payload)), ids, Vector.empty))
    def read[A: JsonValueCodec]: A = readFromString[A](Text.raw(entry.payload))
    try
      if entry.name == Entry.Name("entities/place-aliases.ndjson") then
        val value = read[CatalogueLine.PlaceAlias]
        val target = uid(value.placeUid)
        if references == CataloguePlan.Auxiliary.References.Complete && places.exists(row =>
            row.id == Place.Id.lift.carried(value.alias) && row.uid != target
          )
        then
          Right(
            Row(
              None,
              Set(value.placeUid),
              Vector(Text.placeAlias(value)),
              Vector(
                PlanMerge
                  .OmittedAlias(entry.name, PlanRelabels.Label.lift.carried(value.alias), target, value.createdAt)
              )
            )
          )
        else carried(value.modify(_.placeUid).setTo(target), Set(value.placeUid))
      else if entry.name == Entry.Name("entities/event-aliases.ndjson") then
        val value = read[CatalogueLine.EventAlias]
        val target = uid(value.eventUid)
        if references == CataloguePlan.Auxiliary.References.Complete && events.exists(row =>
            row.id == value.alias && row.uid != target
          )
        then
          Right(
            Row(
              None,
              Set(value.eventUid),
              Vector(Text.eventAlias(value)),
              Vector(
                PlanMerge
                  .OmittedAlias(entry.name, PlanRelabels.Label.lift.carried(value.alias), target, value.createdAt)
              )
            )
          )
        else carried(value.modify(_.eventUid).setTo(target), Set(value.eventUid))
      else if entry.name == Entry.Name("entities/site-types.ndjson") then
        val value = read[CatalogueLine.SiteType]
        carried(
          value
            .modify(_.placeId)
            .using(value =>
              if references == CataloguePlan.Auxiliary.References.Raw then placeIds.getOrElse(value, value) else value
            ),
          Set.empty
        )
      else if entry.name == CatalogueLine.Override.entry then
        carried(read[CatalogueLine.Override].modify(_.placeId).using(renamed(_, references)), Set.empty)
      else if entry.name == Entry.Name("entities/place-removals.ndjson") then
        carried(read[CatalogueLine.Removal].modify(_.placeId).using(renamed(_, references)), Set.empty)
      else if entry.name == Entry.Name("entities/gazetteer-aliases.ndjson") then
        carried(read[CatalogueLine.GazetteerAlias].modify(_.placeId).using(renamed(_, references)), Set.empty)
      else if entry.name == Entry.Name("entities/event-catalogue.ndjson") then
        val value = read[CatalogueLine.Catalogue]
        carried(value.modify(_.eventUid).using(uid), Set(value.eventUid))
      else if entry.name == Entry.Name("entities/corrections.ndjson") then
        val value = read[CatalogueLine.Correction]
        carried(value.modify(_.eventUid).using(_.map(uid)), value.eventUid.toSet)
      else if entry.name == Entry.Name("entities/event-candidates.ndjson") then
        val value = read[CatalogueLine.Candidate]
        carried(
          value.modify(_.eventUid).using(uid).modify(_.sourceUid).using(uid),
          Set(value.eventUid, value.sourceUid)
        )
      else if entry.name == Entry.Name("entities/event-checks.ndjson") then
        val value = read[CatalogueLine.Check]
        carried(value.modify(_.eventUid).using(uid), Set(value.eventUid))
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch
      case _: JsonReaderException =>
        Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, Bundle.File.Lines(1))))

object CatalogueRelations:
  final private case class Row(
      entry: Option[PlanMerge.Entry],
      identities: Set[Id[Record]],
      notes: Vector[PlanQuestions.Text],
      omitted: Vector[PlanMerge.OmittedAlias] = Vector.empty
  )
  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def placeAlias(value: CatalogueLine.PlaceAlias): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"old place id ${unwrap(lift.carried(value.alias))}: names another place here — the bundle's is left out"
      )
    )
    def eventAlias(value: CatalogueLine.EventAlias): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"old event id ${unwrap(lift.carried(value.alias))}: names another event here — the bundle's is left out"
      )
    )
