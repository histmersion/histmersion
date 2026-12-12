package com.histmersion
package api.catalogue.evidence

import api.catalogue.events.Event as WireEvent
import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query}

sealed trait EvidenceOperations[I, O]:
  def operation: Operation[I, O]
  def words: Vector[Command.Word]
  def render(answer: O): Markdown

object EvidenceOperations extends Catalogue[EvidenceOperations], Rendered[EvidenceOperations]:
  case object Attestations
      extends EvidenceOperations[EvidenceOperations.ListInput, Attestation.Page]
      with Requires[Permission.CatalogueRead]:
    def operation: Operation[ListInput, Attestation.Page] =
      Operation(
        id = Operation.Id("attestations"),
        summary = Operation.Summary(
          "list the attestations (granular source references linking findings, events, places and edges to passages), filtered by citekey, target type and target id"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          listInputs.at("api", "attestations"),
          Output.body(Operation.json[Attestation.Page](using pageCodec, pageShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("attestations"))
    def render(answer: Attestation.Page): Markdown = answer.markdownList

  case object AttestationShow
      extends EvidenceOperations[Attestation.Id, Attestation]
      with Requires[Permission.CatalogueRead]:
    def operation: Operation[Attestation.Id, Attestation] =
      Operation(
        id = Operation.Id("attestation"),
        summary = Operation.Summary("one attestation with every selector it carries"),
        surfaces = readable,
        exchange = Exchange.get(
          Input.capture(path[Attestation.Id]("id")).at("api", "attestations"),
          Output.body(Operation.json[Attestation](using attestationCodec, attestationShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("attestations"), Command.Word("show"))
    def render(answer: Attestation): Markdown = answer.markdown

  case object PutAttestation
      extends EvidenceOperations[Attestation.Add, Attestation]
      with Requires[Permission.CatalogueWrite]:
    def operation: Operation[Attestation.Add, Attestation] =
      Operation(
        id = Operation.Id("put_attestation"),
        summary = Operation.Summary(
          "attest: link a target to a passage of a source (quote, character offsets, chunk, page, canvas, CTS URN); a renamed place or event id resolves to its current record"
        ),
        surfaces = writable,
        exchange = Exchange.post(
          Input.body(Operation.json[Attestation.Add](using addCodec, addShape)).at("api", "attestations"),
          Output.body(Operation.json[Attestation](using attestationCodec, attestationShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("attestations"), Command.Word("put"))
    def render(answer: Attestation): Markdown = answer.markdown

  case object PatchAttestation
      extends EvidenceOperations[(Attestation.Id, PatchBody), Attestation]
      with Requires[Permission.CatalogueWrite]:
    def operation: Operation[(Attestation.Id, PatchBody), Attestation] =
      Operation(
        id = Operation.Id("patch_attestation"),
        summary = Operation.Summary("patch the given fields of one attestation"),
        surfaces = writableWithoutMcp,
        exchange = Exchange.patch(
          Input.pair(
            Input.capture(path[Attestation.Id]("id")).at("api", "attestations"),
            Input.body(Operation.json[PatchBody](using patchCodec, patchShape))
          ),
          Output.body(Operation.json[Attestation](using attestationCodec, attestationShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("attestations"), Command.Word("patch"))
    def render(answer: Attestation): Markdown = answer.markdown

  case object DeleteAttestation
      extends EvidenceOperations[Attestation.Id, Attestation]
      with Requires[Permission.CatalogueWrite]:
    def operation: Operation[Attestation.Id, Attestation] =
      Operation(
        id = Operation.Id("delete_attestation"),
        summary = Operation.Summary("remove one attestation, returning the removed record"),
        surfaces = writable,
        exchange = Exchange.delete(
          Input.capture(path[Attestation.Id]("id")).at("api", "attestations"),
          Output.body(Operation.json[Attestation](using attestationCodec, attestationShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("attestations"), Command.Word("delete"))
    def render(answer: Attestation): Markdown = answer.markdown

  case object LinksQuery
      extends EvidenceOperations[EvidenceOperations.LinksInput, EventLinks.Answer]
      with Requires[Permission.CatalogueRead]:
    def operation: Operation[LinksInput, EventLinks.Answer] =
      Operation(
        id = Operation.Id("event_links"),
        summary = Operation.Summary(
          "with `id`: the sources that may discuss the event (scored, proposed); without `id`: the research leads — catalogue events no source in the corpus discusses"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          linksInputs.at("api", "events", "links"),
          Output.body(Operation.json[EventLinks.Answer](using answerCodec, answerShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("event_links"))
    def render(answer: EventLinks.Answer): Markdown =
      answer.links
        .map(_.markdown)
        .orElse(answer.leads.map(_.markdown))
        .fold(Markdown.lines(Vector("_Nothing to show._")))(identity)

  case object LinksForEvent
      extends EvidenceOperations[EvidenceOperations.EventId, EventLinks]
      with Requires[Permission.CatalogueRead]:
    def operation: Operation[EventId, EventLinks] =
      Operation(
        id = Operation.Id("event_links_of"),
        summary = Operation.Summary(
          "the sources that may discuss this event: findings near it in time and space, passages of their text naming it — scored and proposed, unconfirmed"
        ),
        surfaces = readable,
        exchange = Exchange.get(
          Input.capture(path[EventId]("id")).at("api", "events").followedBy("links"),
          Output.body(Operation.json[EventLinks](using linksCodec, linksShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("events"), Command.Word("links"))
    def render(answer: EventLinks): Markdown = answer.markdown

  case object ApplyLinks
      extends EvidenceOperations[(EvidenceOperations.EventId, EventLinks.ApplyRequest), EventLinks.ApplyResult]
      with Requires[Permission.CatalogueWrite]:
    def operation: Operation[(EventId, EventLinks.ApplyRequest), EventLinks.ApplyResult] =
      Operation(
        id = Operation.Id("event_links_apply"),
        summary = Operation.Summary(
          "apply the link decisions for one event: optionally recompute its candidates, confirm some (attesting their " +
            "first passage) and reject others"
        ),
        surfaces = writableWithoutMcp,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[EventId]("id")).at("api", "events").followedBy("links"),
            Input.body(Operation.json[EventLinks.ApplyRequest](using applyRequestCodec, applyRequestShape))
          ),
          Output.body(Operation.json[EventLinks.ApplyResult](using applyResultCodec, applyResultShape))
        )
      )
    def words: Vector[Command.Word] = Vector(Command.Word("events"), Command.Word("links"), Command.Word("apply"))
    def render(answer: EventLinks.ApplyResult): Markdown = answer.markdown

  def operations: Vector[Catalogue.Declared[EvidenceOperations, ?, ?]] =
    val attestations: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(Attestations)
    val show: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(AttestationShow)
    val put: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(PutAttestation)
    val patch: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(PatchAttestation)
    val delete: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(DeleteAttestation)
    val linksQuery: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(LinksQuery)
    val linksForEvent: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(LinksForEvent)
    val applyLinks: Catalogue.Declared[EvidenceOperations, ?, ?] = declare(ApplyLinks)
    Vector(attestations, show, put, patch, delete, linksQuery, linksForEvent, applyLinks)

  def operation[I, O](declared: EvidenceOperations[I, O]): Operation[I, O] = declared.operation

  override def words[I, O](declared: EvidenceOperations[I, O]): Vector[Command.Word] = declared.words

  def markdown[I, O](declared: EvidenceOperations[I, O], asked: I, answer: O): Markdown = declared.render(answer)

  private def pageCodec: JsonValueCodec[Attestation.Page] = summon[KindlingsJsonValueCodec[Attestation.Page]]
  private def pageShape: KindlingsSchema[Attestation.Page] = summon[KindlingsSchema[Attestation.Page]]
  private def attestationCodec: JsonValueCodec[Attestation] = summon[KindlingsJsonValueCodec[Attestation]]
  private def attestationShape: KindlingsSchema[Attestation] = summon[KindlingsSchema[Attestation]]
  private def addCodec: JsonValueCodec[Attestation.Add] = summon[KindlingsJsonValueCodec[Attestation.Add]]
  private def addShape: KindlingsSchema[Attestation.Add] = summon[KindlingsSchema[Attestation.Add]]
  private def patchCodec: JsonValueCodec[PatchBody] = summon[KindlingsJsonValueCodec[PatchBody]]
  private def patchShape: KindlingsSchema[PatchBody] = summon[KindlingsSchema[PatchBody]]
  private def linksCodec: JsonValueCodec[EventLinks] = summon[KindlingsJsonValueCodec[EventLinks]]
  private def linksShape: KindlingsSchema[EventLinks] = summon[KindlingsSchema[EventLinks]]
  private def answerCodec: JsonValueCodec[EventLinks.Answer] = summon[KindlingsJsonValueCodec[EventLinks.Answer]]
  private def answerShape: KindlingsSchema[EventLinks.Answer] = summon[KindlingsSchema[EventLinks.Answer]]
  private def applyRequestCodec: JsonValueCodec[EventLinks.ApplyRequest] =
    summon[KindlingsJsonValueCodec[EventLinks.ApplyRequest]]
  private def applyRequestShape: KindlingsSchema[EventLinks.ApplyRequest] =
    summon[KindlingsSchema[EventLinks.ApplyRequest]]
  private def applyResultCodec: JsonValueCodec[EventLinks.ApplyResult] =
    summon[KindlingsJsonValueCodec[EventLinks.ApplyResult]]
  private def applyResultShape: KindlingsSchema[EventLinks.ApplyResult] =
    summon[KindlingsSchema[EventLinks.ApplyResult]]

  private def listInputs: Input[ListInput] =
    Input
      .quintuple(
        Input.query(query[Option[Citekey]]("citekey").description("only attestations of this source")),
        Input.query(query[Option[TargetType]]("targetType").description("finding|event|event_dating|place|edge")),
        Input.query(query[Option[TargetId]]("targetId").description("only attestations of this target")),
        Input.query(query[Option[Limit]]("limit").description("how many attestations to return")),
        Input.query(query[Option[Offset]]("offset").description("how many attestations to skip"))
      )
      .map[ListInput](fields => (fields._1, fields._2, fields._3, fields._4, fields._5))(value =>
        (value._1, value._2, value._3, value._4, value._5)
      )

  private def linksInputs: Input[LinksInput] =
    Input
      .quintuple(
        Input.query(query[Option[EventId]]("id").description("the event; omit to list the leads")),
        Input.query(query[Option[Year]]("from").description("leads: events overlapping from this signed year")),
        Input.query(query[Option[Year]]("to").description("leads: events overlapping up to this signed year")),
        Input.query(query[Option[Limit]]("limit").description("how many rows to return")),
        Input.query(query[Option[Offset]]("offset").description("how many rows to skip"))
      )
      .map[LinksInput](fields => (fields._1, fields._2, fields._3, fields._4, fields._5))(value =>
        (value._1, value._2, value._3, value._4, value._5)
      )

  private def readable: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale(
        "the attestations and the event links are read with catalogue.read; only the list and the query are MCP tools"
      )
    )

  private def writable: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli, Surface.Mcp),
      Rationale(
        "the attestation writes need catalogue.write — master exposed put_attestation and delete_attestation over MCP too"
      )
    )

  private def writableWithoutMcp: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the attestation patch is REST and CLI only; master had no patch tool")
    )

  type ListInput = (
      Option[Citekey],
      Option[TargetType],
      Option[TargetId],
      Option[Limit],
      Option[Offset]
  )

  type LinksInput = (
      Option[EventId],
      Option[Year],
      Option[Year],
      Option[Limit],
      Option[Offset]
  )

  type EventId = EventId.T
  object EventId extends Newtype[String, Pure]

  type Year = Year.T
  object Year extends Newtype[Long, Pure]

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type TargetType = TargetType.T
  object TargetType extends Newtype[String, Pure]

  type TargetId = TargetId.T
  object TargetId extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]
