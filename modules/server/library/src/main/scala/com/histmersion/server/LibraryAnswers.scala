package com.histmersion
package server

import api.kernel.problem.{Problem as WireProblem}
import domain.kernel.problem.Problem
import domain.library.LibraryControllers
import domain.library.SourceProposalEffect
import domain.library.acquisition.{AcquireWording, Acquiring, Discovery, DiscoveryWording, Identifier, Scholarly, Sweeping, Worklist}
import domain.library.citations.Edge
import domain.library.collections.{Collection, CollectionWording}
import domain.library.formatting.{Format, FormatWording}
import domain.library.ingest.{Controllers as IngestControllers, Ingest, Originals, Wording as IngestWording}
import domain.library.managers.{EnrichKind, WatchBacklog, WatchKind}
import domain.library.notes.{NotePublication, SourceNote}
import domain.library.search.Histogram
import domain.library.sources.{Deletion, Passages, Patch, Rename, Source}
import domain.library.workflows.{AcquisitionSweep, EnrichmentCheck, EnrichSource}
import kernel.boundary.text.Show.shown
import operations.registry.Answers

final class LibraryAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case SourceProposalEffect.Problem.Stale(citekey) =>
      UtilAnswers.entry(
        WireProblem.Group("approval"),
        WireProblem.Case("Stale"),
        UtilAnswers.text(s"source '${citekey.shown}' changed after the proposal")
      )
    case Histogram.Refusal.UnknownGrouping(_) =>
      LibraryAnswers.library(LibraryControllers.Problem.Malformed(Histogram.AxisWord.typeName))
    case EnrichKind.Refused.NotSource(target) =>
      UtilAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("NotSource"),
        UtilAnswers.text(s"'${target.shown}' is no source")
      )
    case EnrichKind.Refused.Unknown(target) =>
      UtilAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("Unknown"),
        UtilAnswers.text(s"'${target.shown}' is no source, article or goal")
      )
    case WatchKind.Refused.Unknown(target) =>
      UtilAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("Unwatched"),
        UtilAnswers.text(s"'${target.shown}' is neither a goal nor a DOI")
      )
    case WatchBacklog.Refused.NoWatcher =>
      UtilAnswers.entry(
        WireProblem.Group("managers"),
        WireProblem.Case("NoWatcher"),
        UtilAnswers.text("only a watcher's sweep parks a work in the ingest backlog")
      )
    case problem: Worklist.Problem     => LibraryAnswers.worklist(problem)
    case asked: Identifier.Problem     => DiscoveryWording.identifier(asked)
    case asked: Discovery.Problem      => DiscoveryWording.discovery(asked)
    case upstream: Scholarly.Problem   => DiscoveryWording.scholarly(upstream)
    case acquiring: Acquiring.Problem  => AcquireWording.problem(acquiring)
    case Sweeping.Problem.GoalRequired =>
      UtilAnswers.entry(
        WireProblem.Group("candidates"),
        WireProblem.Case("GoalRequired"),
        WireProblem.Text("goal is required")
      )
    case collection: Collection.Problem      => CollectionWording.problem(collection)
    case source: Source.Problem              => LibraryAnswers.source(source)
    case refused: Format.Refused             =>
      UtilAnswers.entry(
        WireProblem.Group("formatting"),
        WireProblem.Case("Strict"),
        WireProblem.Text.lift.carried(FormatWording.refused(refused))
      )
    case noted: SourceNote.Problem             => LibraryAnswers.note(noted)
    case noted: NotePublication.Problem        => LibraryAnswers.note(noted)
    case patched: Patch.Problem                => LibraryAnswers.patched(patched)
    case linked: Edge.Problem                  => LibraryAnswers.edge(linked)
    case renamed: Rename.Problem               => LibraryAnswers.renamed(renamed)
    case deletion: Deletion.Problem            => LibraryAnswers.deleted(deletion)
    case found: Passages.Problem               => LibraryAnswers.passages(found)
    case upload: Ingest.Problem                => IngestWording.problem(upload)
    case stored: Originals.Problem             => IngestWording.original(stored)
    case request: IngestControllers.Problem    => IngestWording.request(request)
    case asked: LibraryControllers.Problem     => LibraryAnswers.library(asked)
    case SeedControllers.Problem.Unconfigured =>
      UtilAnswers.entry(
        WireProblem.Group("seed"),
        WireProblem.Case("Unconfigured"),
        WireProblem.Text("the server has no corpus folder: set histmersion.corpus.dir (HISTMERSION_CORPUS_DIR)")
      )
    case SeedControllers.Problem.Outside =>
      UtilAnswers.entry(
        WireProblem.Group("seed"),
        WireProblem.Case("Outside"),
        WireProblem.Text("the folder is not inside the server's corpus folder")
      )
    case EnrichSource.Refused.NoText(citekey) =>
      UtilAnswers.entry(
        WireProblem.Group("library"),
        WireProblem.Case("NoText"),
        UtilAnswers.text(s"[[${citekey.shown}]] has no stored text to enrich; ingest its text first")
      )
    case AcquisitionSweep.Refused.BacklogUnavailable =>
      UtilAnswers.entry(
        WireProblem.Group("library"),
        WireProblem.Case("BacklogUnavailable"),
        UtilAnswers.text("the ingest backlog is not connected")
      )
    case AcquisitionSweep.Refused.CandidateLimit =>
      UtilAnswers.entry(
        WireProblem.Group("library"),
        WireProblem.Case("CandidateLimit"),
        UtilAnswers.text("the candidate limit must be positive")
      )
    case AcquisitionSweep.Refused.NoLegalCopy(doi) =>
      UtilAnswers.entry(
        WireProblem.Group("NotFound"),
        WireProblem.Case("Copy"),
        UtilAnswers.text(s"no legal copy of ${doi.shown} was found")
      )
    case problem: EnrichmentCheck.Refused =>
      UtilAnswers.entry(
        WireProblem.Group("content"),
        WireProblem.Case("Proposal"),
        WireProblem.Text.lift.carried(EnrichmentCheck.Refused.sentence(problem))
      )
    case _ => lower.wire(problem)

object LibraryAnswers:
  def apply(): LibraryAnswers = new LibraryAnswers(MediaAnswers())

  import UtilAnswers.{entry, text}

  private def source(problem: Source.Problem): WireProblem = problem match
    case Source.Problem.Missing(_) =>
      entry(WireProblem.Group("source"), WireProblem.Case("Missing"), WireProblem.Text("no source has this citekey"))
    case Source.Problem.Renamed(_, _) =>
      entry(
        WireProblem.Group("source"),
        WireProblem.Case("Renamed"),
        WireProblem.Text("the citekey is an old one of a renamed source — write to its current citekey instead")
      )

  private def note(problem: NotePublication.Problem): WireProblem = problem match
    case NotePublication.Problem.InvalidBase64(name, _) =>
      entry(
        WireProblem.Group("note"),
        WireProblem.Case("InvalidBase64"),
        text(s"figure '${name.shown}' is not valid base64")
      )
    case NotePublication.Problem.Unusable =>
      entry(
        WireProblem.Group("note"),
        WireProblem.Case("Unusable"),
        WireProblem.Text("the note contains a non-image, empty figure or one larger than limits.asset-bytes")
      )

  private def note(problem: SourceNote.Problem): WireProblem =
    val group = WireProblem.Group("note")
    problem match
      case SourceNote.Problem.Unframed =>
        entry(group, WireProblem.Case("Unframed"), WireProblem.Text("no YAML frontmatter in the note"))
      case SourceNote.Problem.Unnamed =>
        entry(
          group,
          WireProblem.Case("Unnamed"),
          WireProblem.Text("note has no citekey (none in the frontmatter, none supplied)")
        )
      case SourceNote.Problem.Malformed(_) =>
        entry(
          group,
          WireProblem.Case("Malformed"),
          WireProblem.Text("the note names a citekey, a year or a coordinate the library cannot hold")
        )
      case SourceNote.Problem.Unrelated =>
        entry(
          group,
          WireProblem.Case("Unrelated"),
          WireProblem.Text("a relation in the note names no source or a kind of edge the library does not know")
        )
      case SourceNote.Problem.OpenPeriod =>
        entry(
          group,
          WireProblem.Case("OpenPeriod"),
          WireProblem.Text(
            "a period in the note has a start without an end or an end without a start; a source and its findings " +
              "keep only closed periods, so give both years or remove the period"
          )
        )

  private def deleted(problem: Deletion.Problem): WireProblem = problem match
    case Deletion.Problem.Referenced(_, _, _) =>
      entry(
        WireProblem.Group("source"),
        WireProblem.Case("Referenced"),
        WireProblem.Text(
          "the source is referred to by another area's rows — remove those references first (there is no override)"
        )
      )

  private def passages(problem: Passages.Problem): WireProblem =
    val group = WireProblem.Group("passages")
    problem match
      case Passages.Problem.Unasked =>
        entry(group, WireProblem.Case("Unasked"), WireProblem.Text("say what text to find"))
      case Passages.Problem.Malformed(_, _, _) =>
        entry(
          group,
          WireProblem.Case("Malformed"),
          WireProblem.Text("the pattern is not a regular expression the server reads")
        )
      case Passages.Problem.Slow(_, _) =>
        entry(
          group,
          WireProblem.Case("Slow"),
          WireProblem.Text(
            "the pattern ran longer over the source than the setting histmersion.limits.passages.regex-timeout-ms allows"
          )
        )

  private def library(problem: LibraryControllers.Problem): WireProblem = problem match
    case LibraryControllers.Problem.Malformed(_) =>
      entry(
        WireProblem.Group("library"),
        WireProblem.Case("Malformed"),
        WireProblem.Text(
          "the request names a value the library cannot hold: a citekey, a year, a coordinate, or a word outside " +
            "its vocabulary (a status, sort, facet field, histogram axis or unit)"
        )
      )
    case LibraryControllers.Problem.HalfPeriod =>
      entry(
        WireProblem.Group("library"),
        WireProblem.Case("HalfPeriod"),
        WireProblem.Text("a period needs both its start and its end, or neither")
      )
    case LibraryControllers.Problem.NotClearable(field) =>
      entry(WireProblem.Group("library"), WireProblem.Case("NotClearable"), notClearable(field))

  private def notClearable(field: LibraryControllers.Problem.Required): WireProblem.Text = field match
    case LibraryControllers.Problem.Required.Title =>
      WireProblem.Text(
        "the json data at body cannot be read — metadata: metadata.title cannot be cleared — null is accepted " +
          "only on year, venue, doi, provenance, calibreId; omit a field to leave it alone"
      )
    case LibraryControllers.Problem.Required.Authors =>
      WireProblem.Text(
        "the json data at body cannot be read — metadata: metadata.authors cannot be cleared — null is accepted " +
          "only on year, venue, doi, provenance, calibreId; omit a field to leave it alone"
      )
    case LibraryControllers.Problem.Required.Status =>
      WireProblem.Text(
        "the json data at body cannot be read — metadata: metadata.status cannot be cleared — null is accepted " +
          "only on year, venue, doi, provenance, calibreId; omit a field to leave it alone"
      )

  private def patched(problem: Patch.Problem): WireProblem =
    val group = WireProblem.Group("source")
    problem match
      case Patch.Problem.Stale(_, _) =>
        entry(
          group,
          WireProblem.Case("Stale"),
          WireProblem.Text("the source changed since the time ifUpdatedAt names; read it again")
        )
      case Patch.Problem.ClearedAndSet(_) =>
        entry(
          group,
          WireProblem.Case("ClearedAndSet"),
          WireProblem.Text("a metadata field is both given and listed in clear")
        )
      case Patch.Problem.SupersededUnlinked(_) =>
        entry(
          group,
          WireProblem.Case("SupersededUnlinked"),
          WireProblem.Text("a superseded source needs a superseded_by edge to the work that supersedes it")
        )
      case Patch.Problem.CalibreNotNumeric(_) =>
        entry(group, WireProblem.Case("CalibreNotNumeric"), WireProblem.Text("a Calibre id is a number"))

  private def renamed(problem: Rename.Problem): WireProblem =
    val group = WireProblem.Group("source")
    problem match
      case Rename.Problem.Same(_) =>
        entry(group, WireProblem.Case("Same"), WireProblem.Text("the source already has this citekey"))
      case Rename.Problem.NotLinkShaped(_) =>
        entry(
          group,
          WireProblem.Case("NotLinkShaped"),
          WireProblem.Text(
            "the new citekey is a valid citekey but not a link-shaped one: a [[link]] to it would resolve to an " +
              "article. Use lower-case letters, digits and '_' with a four-digit year or an underscore " +
              "(e.g. page1959_history)"
          )
        )
      case Rename.Problem.Taken(_) =>
        entry(group, WireProblem.Case("Taken"), WireProblem.Text("another source has the new citekey"))
      case Rename.Problem.Aliased(_, _) =>
        entry(
          group,
          WireProblem.Case("Aliased"),
          WireProblem.Text("the new citekey is a former citekey of another source, and still names it")
        )
      case Rename.Problem.Collides(_, _) =>
        entry(
          group,
          WireProblem.Case("Collides"),
          WireProblem.Text("findings are already stored under the new citekey")
        )

  private def edge(problem: Edge.Problem): WireProblem =
    val group = WireProblem.Group("source")
    problem match
      case Edge.Problem.StoredOn(_, _, _, _) =>
        entry(
          group,
          WireProblem.Case("StoredOn"),
          WireProblem.Text(
            "an edge whose src names another source is stored on that source, not here: patch that source to " +
              "record it"
          )
        )
      case Edge.Problem.ToItself(_) =>
        entry(
          group,
          WireProblem.Case("ToItself"),
          WireProblem.Text("an edge leads from a source to another one: its dst names this source")
        )

  private def worklist(problem: Worklist.Problem): WireProblem =
    val (kind, text) = problem match
      case Worklist.Problem.BlankText => (WireProblem.Case("BlankText"), WireProblem.Text("queue item text is empty"))
      case Worklist.Problem.MissingDoi(_) =>
        (WireProblem.Case("MissingDoi"), WireProblem.Text("the acquisition item text must name its claimed DOI"))
      case Worklist.Problem.Missing(_) =>
        (WireProblem.Case("Missing"), WireProblem.Text("no acquisition item has this id"))
      case Worklist.Problem.NotOpen(_) =>
        (WireProblem.Case("NotOpen"), WireProblem.Text("the acquisition item is not open"))
      case Worklist.Problem.Unknown(_) =>
        (WireProblem.Case("Unknown"), WireProblem.Text("the request names an unknown state or filter"))
      case Worklist.Problem.Unavailable =>
        (
          WireProblem.Case("Unavailable"),
          WireProblem.Text("acquisition verdicts need the fetch-generation host, which is not connected yet")
        )
      case Worklist.Problem.IncompleteState =>
        (
          WireProblem.Case("IncompleteState"),
          WireProblem.Text(
            "decision, task and paused-run state is unavailable; request kind=acquisition for acquisition state"
          )
        )
    entry(WireProblem.Group("acquire"), kind, text)
