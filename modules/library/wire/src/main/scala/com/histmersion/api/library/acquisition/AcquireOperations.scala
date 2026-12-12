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
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import util.nonempty.NonEmptyVector

sealed trait AcquireOperations[I, O]

object AcquireOperations extends Catalogue[AcquireOperations], Rendered[AcquireOperations]:
  def markdown[I, O](declared: AcquireOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Ingest      => IngestedMarkdown.of(answer)
    case AgentIngest => IngestedMarkdown.of(answer)

  case object Ingest extends AcquireOperations[Requested.Ingest, Ingested] with Requires[Permission.LibraryWrite]
  case object AgentIngest extends AcquireOperations[Requested.Ingest, Ingested] with Requires[Permission.LibraryWrite]

  override def words[I, O](declared: AcquireOperations[I, O]): Vector[Command.Word] = declared match
    case Ingest      => Vector(Command.Word("ingest"))
    case AgentIngest => Vector(Command.Word("ingest"), Command.Word("agent"))

  override def guidance[I, O](declared: AcquireOperations[I, O]): Option[Operation.Guidance] = declared match
    case AgentIngest =>
      Some(
        Operation.Guidance(
          "Ingest by DOI or arXiv id through the legal open-access chain only: legalOnly false is always refused for agents. A work with no legal copy is still created from its metadata; its drop-in says how a person adds the file."
        )
      )
    case Ingest => None

  def operations: Vector[Catalogue.Declared[AcquireOperations, ?, ?]] =
    val ingest: Catalogue.Declared[AcquireOperations, ?, ?] = declare(Ingest)
    val agent: Catalogue.Declared[AcquireOperations, ?, ?] = declare(AgentIngest)
    Vector(ingest, agent)

  def operation[I, O](declared: AcquireOperations[I, O]): Operation[I, O] = declared match
    case Ingest =>
      Operation(
        id = Operation.Id("acquire_ingest"),
        summary = Operation.Summary(
          "ingest a work by DOI, arXiv id or citekey: its metadata, a legal copy queued for OCR, edges, assessment"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("a person's ingest, which may turn the legal-only chain off; an agent's is ingest_doi")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Requested.Ingest]).at("api", "acquire", "ingest"),
          Output.body(Operation.json[Ingested])
        )
      )
    case AgentIngest =>
      Operation(
        id = Operation.Id("ingest_doi"),
        summary = Operation.Summary(
          "ingest a work by DOI or arXiv id through the legal open-access chain, as an agent may"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale("an agent's ingest, held to the legal chain; a person's is acquire_ingest")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Requested.Ingest]).at("api", "acquire", "ingest", "agent"),
          Output.body(Operation.json[Ingested])
        )
      )
