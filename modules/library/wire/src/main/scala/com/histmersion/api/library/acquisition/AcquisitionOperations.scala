package com.histmersion
package api.library.acquisition

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, plainBody, query}

sealed trait AcquisitionOperations[I, O]

object AcquisitionOperations extends Catalogue[AcquisitionOperations], Rendered[AcquisitionOperations]:
  def markdown[I, O](declared: AcquisitionOperations[I, O], asked: I, answer: O): Markdown =
    AcquisitionMarkdown.of(declared, answer)

  case object List
      extends AcquisitionOperations[Option[Worklist.All], Worklist.Listed]
      with Requires[Permission.LibraryRead]
  case object Add extends AcquisitionOperations[Worklist.New, Worklist] with Requires[Permission.LibraryWrite]
  case object Edit
      extends AcquisitionOperations[(Worklist.Id, Worklist.Edit), Worklist]
      with Requires[Permission.LibraryWrite]
  case object Remove extends AcquisitionOperations[Worklist.Id, Worklist] with Requires[Permission.LibraryWrite]
  case object Export extends AcquisitionOperations[Unit, Worklist.Document] with Requires[Permission.LibraryRead]
  case object Candidates
      extends AcquisitionOperations[
        (Option[Worklist.Goal], Option[Candidate.State], Option[Candidate.Limit], Option[Candidate.Offset]),
        Candidate.Listed
      ]
      with Requires[Permission.LibraryRead]
  case object Mark
      extends AcquisitionOperations[Candidate.Mark, Candidate.Marked]
      with Requires[Permission.LibraryWrite]
  case object Watches
      extends AcquisitionOperations[Worklist.Goal, Vector[Candidate.Watch]]
      with Requires[Permission.LibraryRead]
  case object State
      extends AcquisitionOperations[
        (Option[Research.Who], Option[Worklist.Goal], Option[Research.Kind]),
        Research.State
      ]
      with Requires[Permission.LibraryRead]
  case object Why extends AcquisitionOperations[Worklist.Id, Research.History] with Requires[Permission.LibraryRead]

  override def words[I, O](declared: AcquisitionOperations[I, O]): Vector[Command.Word] = declared match
    case List       => Vector(Command.Word("acquire"), Command.Word("list"))
    case Add        => Vector(Command.Word("acquire"), Command.Word("add"))
    case Edit       => Vector(Command.Word("acquire"), Command.Word("done"))
    case Remove     => Vector(Command.Word("acquire"), Command.Word("rm"))
    case Export     => Vector(Command.Word("acquire"), Command.Word("export"))
    case Candidates => Vector(Command.Word("candidates"), Command.Word("list"))
    case Mark       => Vector(Command.Word("candidates"), Command.Word("mark"))
    case Watches    => Vector(Command.Word("candidates"), Command.Word("watches"))
    case State      => Vector(Command.Word("state"))
    case Why        => Vector(Command.Word("acquire"), Command.Word("why"))

  def operations: Vector[Catalogue.Declared[AcquisitionOperations, ?, ?]] =
    val list: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(List)
    val add: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Add)
    val edit: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Edit)
    val remove: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Remove)
    val exported: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Export)
    val candidates: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Candidates)
    val mark: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Mark)
    val watches: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Watches)
    val state: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(State)
    val why: Catalogue.Declared[AcquisitionOperations, ?, ?] = declare(Why)
    Vector(list, add, edit, remove, exported, candidates, mark, watches, state, why)

  def operation[I, O](declared: AcquisitionOperations[I, O]): Operation[I, O] = declared match
    case List =>
      Operation(
        id = Operation.Id("acquire_list"),
        summary = Operation.Summary("the acquisition list, with its stored checks"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.query(query[Option[Worklist.All]]("all")).at("api", "queue", "acquire"),
          Output.body(Operation.json[Worklist.Listed])
        )
      )
    case Add =>
      Operation(
        id = Operation.Id("acquire_add"),
        summary = Operation.Summary("add an item to the acquisition list"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Worklist.New]).at("api", "queue", "acquire"),
          Output.body(Operation.json[Worklist])
        )
      )
    case Edit =>
      Operation(
        id = Operation.Id("acquire_edit"),
        summary = Operation.Summary("change an acquisition item or mark it done"),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input
            .pair(
              Input.capture(path[Worklist.Id]("id")).at("api", "queue", "items"),
              Input.body(Operation.json[Worklist.Edit])
            ),
          Output.body(Operation.json[Worklist])
        )
      )
    case Remove =>
      Operation(
        id = Operation.Id("acquire_remove"),
        summary = Operation.Summary("remove an acquisition item"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(
          Input.capture(path[Worklist.Id]("id")).at("api", "queue", "items"),
          Output.body(Operation.json[Worklist])
        )
      )
    case Export =>
      Operation(
        id = Operation.Id("acquire_export"),
        summary = Operation.Summary("export the acquisition list as Markdown"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "queue", "acquire", "export"),
          Output.body(plainBody[Worklist.Document])
        )
      )
    case Candidates =>
      Operation(
        id = Operation.Id("candidates"),
        summary = Operation.Summary("a goal's or every goal's candidates in one state"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .quadruple(
              Input.query(query[Option[Worklist.Goal]]("goal")),
              Input.query(query[Option[Candidate.State]]("state")),
              Input.query(query[Option[Candidate.Limit]]("limit")),
              Input.query(query[Option[Candidate.Offset]]("offset"))
            )
            .at("api", "acquire", "candidates"),
          Output.body(Operation.json[Candidate.Listed])
        )
      )
    case Mark =>
      Operation(
        id = Operation.Id("candidates_mark"),
        summary = Operation.Summary("mark candidates new, seen, queued or dismissed"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Candidate.Mark]).at("api", "acquire", "candidates", "mark"),
          Output.body(Operation.json[Candidate.Marked])
        )
      )
    case Watches =>
      Operation(
        id = Operation.Id("candidate_watches"),
        summary = Operation.Summary("the saved watermarks and last results for a goal's watches"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.query(query[Worklist.Goal]("goal")).at("api", "acquire", "candidates", "watches"),
          Output.body(
            Operation.json[Vector[Candidate.Watch]](using
              summon[KindlingsJsonValueCodec[Vector[Candidate.Watch]]],
              summon[KindlingsSchema[Vector[Candidate.Watch]]]
            )
          )
        )
      )
    case State =>
      Operation(
        id = Operation.Id("research_state"),
        summary = Operation.Summary("The research state: every open acquisition and who acts next"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .triple(
              Input.query(query[Option[Research.Who]]("who")),
              Input.query(query[Option[Worklist.Goal]]("goal")),
              Input.query(query[Option[Research.Kind]]("kind"))
            )
            .at("api", "research", "state"),
          Output.body(Operation.json[Research.State])
        )
      )
    case Why =>
      Operation(
        id = Operation.Id("acquire_why"),
        summary = Operation.Summary("Why one acquisition-list item is where it is: its verdict and its kept attempts"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.capture(path[Worklist.Id]("id")).at("api", "research", "state", "acquisitions"),
          Output.body(Operation.json[Research.History])
        )
      )
