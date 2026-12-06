package com.histmersion.api.library.checks

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Check(rule: Check.Rule, description: Check.Description, count: Check.Count, items: Vector[Check.Item])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Check:
  enum Rule derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("dangling-edges") case DanglingEdges
    @named("unresolved-short-citekeys") case UnresolvedShortCitekeys
    @named("no-findings") case NoFindings
    @named("no-period") case NoPeriod
    @named("no-regions") case NoRegions
    @named("empty-summary") case EmptySummary
    @named("unassessed-status") case UnassessedStatus
    @named("duplicate-doi") case DuplicateDoi
    @named("duplicate-sha256") case DuplicateSha256
    @named("orphan-sources") case OrphanSources
    @named("stale-chunks") case StaleChunks
    @named("undated-findings") case UndatedFindings
    @named("unlocated-findings") case UnlocatedFindings
    @named("legacy-figure-links") case LegacyFigureLinks
    @named("non-canonical-tag") case NonCanonicalTag
    @named("missing-year") case MissingYear
    @named("year-citekey-mismatch") case YearCitekeyMismatch
    @named("author-pipe") case AuthorPipe
    @named("superseded-without-edge") case SupersededWithoutEdge
    @named("note-markdown") case NoteMarkdown

    def description: Description = this match
      case DanglingEdges =>
        Description(
          "edge targets that are not citekeys — dead references and unresolved [[wikilinks]]; the ones SHAPED like a citekey (a four-digit year) are listed first, because the rest are links to concept articles"
        )
      case UnresolvedShortCitekeys =>
        Description(
          "dangling edge targets that ARE a prefix of one or more real citekeys — `lint --fix` rewrites the unambiguous ones"
        )
      case NoFindings       => Description("sources with no findings mined out of them yet (un-enriched)")
      case NoPeriod         => Description("sources with no deep-time period, so they appear on no timeline")
      case NoRegions        => Description("sources with no regions, so they appear in no region tree")
      case EmptySummary     => Description("sources whose summary is missing or blank")
      case UnassessedStatus => Description("sources still at status=unassessed")
      case DuplicateDoi     => Description("the same DOI stored under more than one citekey")
      case DuplicateSha256  =>
        Description("the same file hash stored under more than one citekey (skipped while the column is unpopulated)")
      case OrphanSources =>
        Description("sources with no incoming and no outgoing edges — cited by nothing, citing nothing")
      case StaleChunks =>
        Description("sources that have a body but no full-text chunks — `lint --fix` reindexes them")
      case UndatedFindings   => Description("findings with no period, so they are invisible to every time filter")
      case UnlocatedFindings => Description("findings with neither coordinates nor a region — invisible on the map")
      case LegacyFigureLinks =>
        Description(
          "bodies whose figures still point at a `figures/…` path (usually the converter's own absolute path) instead of the canonical `assets/…` — they render as 0×0 images; re-import the note (`histmersion seed --force`) to rewrite them"
        )
      case NonCanonicalTag     => Description("tags not in lowercase_snake_case (the canonical form)")
      case MissingYear         => Description("sources with no publication year — rendered as n.d.")
      case YearCitekeyMismatch =>
        Description("the four-digit year in the citekey does not match the stored publication year")
      case AuthorPipe =>
        Description("author names containing a pipe '|' — likely a parse artifact (\"Cline| Eric H.\")")
      case SupersededWithoutEdge =>
        Description("sources with status=superseded but no superseded_by edge — set the edge or change the status")

      case NoteMarkdown =>
        Description(
          "the same formatting check over each source's summary and notes (`histmersion lint --source <citekey> --fix`)"
        )

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  final case class Item(citekey: Citekey, detail: Detail) derives KindlingsJsonValueCodec, KindlingsSchema

  type Applied = Applied.T
  object Applied extends Newtype[String, Pure]

  final case class Fixed(
      applied: Vector[Applied],
      edgesResolved: Count,
      sourcesReindexed: Count,
      chunksWritten: Count,
      remaining: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
