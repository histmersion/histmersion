package com.histmersion
package api.kernel.operation

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

final case class Projection(
    argument: Option[Command.Parameter.Name] = None,
    argumentPresence: Command.Parameter.Presence = Command.Parameter.Presence.Required,
    switches: Vector[Command.Parameter.Name] = Vector.empty,
    fields: Vector[Projection.Field] = Vector.empty,
    groups: Vector[Projection.Group] = Vector.empty,
    baseline: Option[Command.Parameter.Name] = None,
    alternatives: Vector[Vector[Command.Parameter.Name]] = Vector.empty,
    files: Option[Projection.Files] = None,
    transfer: Option[Projection.Transfer] = None,
    verdict: Option[Vector[Command.Parameter.Name]] = None,
    confirmation: Option[Projection.Prompt],
    job: Option[Projection.Job],
    action: Option[Projection.Action] = None,
    assignments: Vector[Projection.Assignment] = Vector.empty
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Projection:
  final case class Assignment(
      option: Command.Parameter.Name,
      path: Vector[Command.Parameter.Name],
      key: Command.Parameter.Name,
      value: Command.Parameter.Name
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Action(
      apply: Command.Parameter.Name,
      preview: Command.Parameter.Name,
      target: Vector[Command.Word],
      follow: Command.Parameter.Name,
      mode: Action.Mode = Action.Mode.Preview,
      following: Action.Following = Action.Following.Requested,
      single: Vector[Command.Parameter.Name] = Vector.empty
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  object Action:
    enum Mode derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      case Preview, Apply

    enum Following derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      case Automatic, Requested

  type Prompt = Prompt.T
  object Prompt extends Newtype[String, Pure]

  @encodedName("CliJobWorkflow")
  final case class Job(
      command: Vector[Command.Word],
      id: Vector[Command.Parameter.Name],
      state: Vector[Command.Parameter.Name],
      pending: Vector[Command.Segment.Text],
      done: Command.Segment.Text,
      problems: Vector[Command.Parameter.Name],
      noWait: Command.Parameter.Name
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Transfer(
      output: Command.Parameter.Name,
      download: Vector[Command.Word],
      file: Vector[Command.Parameter.Name],
      follow: Option[Follow],
      directory: Option[Command.Parameter.Name] = None
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Follow(
      command: Vector[Command.Word],
      state: Vector[Command.Parameter.Name],
      running: Command.Segment.Text,
      done: Command.Segment.Text,
      problems: Vector[Command.Parameter.Name]
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("CliProjectionField")
  final case class Field(option: Command.Parameter.Name, path: Vector[Command.Parameter.Name], encoding: Encoding)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Encoding derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    case Text, Trimmed, Csv, Json, TextFile, BodyFile, JsonFile, JsonArrayFile, Span, Range, Reason, Pair, Repeated

  final case class Group(path: Command.Parameter.Name, clear: Option[Command.Parameter.Name])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Files derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    case Import(
        target: Vector[Command.Word],
        note: Note,
        mode: Mode,
        follow: Vector[Command.Word],
        identity: Option[Lookup]
    )
    case Export(index: Vector[Command.Word], placement: Lookup, note: Note)
    case Mirror(render: Vector[Command.Word], sections: Vector[Section] = Vector.empty)
    case Seed(
        sources: Vector[Command.Word],
        directory: Command.Segment.Text,
        resolve: Vector[Command.Word],
        articles: Vector[Command.Word]
    )

    def relocated: Vector[Section] = this match
      case Mirror(_, sections)   => sections
      case Import(_, _, _, _, _) => Vector.empty
      case Export(_, _, _)       => Vector.empty
      case Seed(_, _, _, _)      => Vector.empty

  @encodedName("CliMirrorSection")
  final case class Section(
      name: Command.Segment.Text,
      directory: Command.Parameter.Name,
      skip: Command.Parameter.Name
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Lookup(
      command: Vector[Command.Word],
      parameters: Vector[Value],
      path: Vector[Command.Parameter.Name]
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Value(name: Command.Parameter.Name, text: Command.Segment.Text)
      derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  enum Mode derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    case Single, Directory

  @encodedName("CliProjectionNote")
  final case class Note(
      kinds: Vector[Command.Parameter.Name],
      skip: Vector[Command.Parameter.Name],
      noun: Command.Parameter.Name,
      input: Note.Input,
      result: Note.Result
  ) derives CanEqual,
        KindlingsJsonValueCodec,
        KindlingsSchema

  object Note:
    final case class Input(
        text: Command.Parameter.Name,
        slug: Command.Parameter.Name,
        kind: Command.Parameter.Name,
        mtime: Command.Parameter.Name,
        force: Command.Parameter.Name,
        strict: Command.Parameter.Name,
        local: Option[Local] = None,
        omit: Vector[Command.Parameter.Name] = Vector.empty
    ) derives CanEqual,
          KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Local(
        path: Command.Parameter.Name,
        identity: Command.Parameter.Name,
        body: Command.Parameter.Name,
        attachments: Command.Parameter.Name,
        directory: Command.Segment.Text,
        fallback: Command.Segment.Text,
        parents: Count,
        maxBytes: Size
    ) derives CanEqual,
          KindlingsJsonValueCodec,
          KindlingsSchema

    type Count = Count.T
    object Count extends Newtype[Long, Pure]

    type Size = Size.T
    object Size extends Newtype[Long, Pure]

    final case class Result(
        imported: Command.Parameter.Name,
        skipped: Command.Parameter.Name,
        failed: Command.Parameter.Name,
        slug: Vector[Command.Parameter.Name]
    ) derives CanEqual,
          KindlingsJsonValueCodec,
          KindlingsSchema
