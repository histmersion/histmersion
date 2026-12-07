package com.histmersion.domain.catalogue.periods

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.annotation.tailrec

final case class PeriodoDataset private (
    authorities: Vector[PeriodoDataset.Authority],
    parents: Map[PeriodoDataset.ParentsKey, PeriodoDataset.ParentsValue],
    skipped: Vector[SkippedPeriod],
    presets: Map[PeriodoDataset.PresetsKey, PresetRegion],
    version: Option[PeriodoDataset.Version]
)

object PeriodoDataset:
  type ParentsKey = ParentsKey.T
  object ParentsKey extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): ParentsKey = carry(raw)

  type ParentsValue = ParentsValue.T
  object ParentsValue extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): ParentsValue = carry(raw)

  type PresetsKey = PresetsKey.T
  object PresetsKey extends Newtype[String, Pure]:
    private[periods] def lifted(raw: String): PresetsKey = carry(raw)

  type Version = Version.T
  object Version extends Newtype[Int, Pure]:
    private[periods] def lifted(raw: Int): Version = carry(raw)

  type IsoYear = IsoYear.T
  object IsoYear extends Newtype[Long, Pure]:
    private[periods] def lifted(raw: Long): IsoYear = carry(raw)

  final case class Bounds(minYear: Year, maxYear: Year)

  private def spanFactor: Long = 3L
  private def minImplausibleSpan: Long = 1000L
  private def minSiblings: Int = 3

  private[catalogue] def curated(dataset: PeriodoDataset): Boolean =
    dataset.parents.nonEmpty || dataset.presets.nonEmpty

  private[periods] def only(dataset: PeriodoDataset, ids: Set[HistoricalPeriod.Id]): PeriodoDataset =
    if ids.isEmpty then dataset
    else
      PeriodoDataset(
        authorities = dataset.authorities.filter(authority => ids.contains(authority.id)),
        parents = dataset.parents,
        skipped = dataset.skipped.filter(skipped => ids.exists(id => skipped.id.shown.startsWith(id.shown))),
        presets = dataset.presets,
        version = dataset.version
      )

  def parse(body: PeriodsOperations.DatasetBody, bounds: Bounds): Either[Problems, PeriodoDataset] =
    val document =
      try Right(readFromString[Json](body.shown)(using jsonValueCodec))
      catch
        case _: JsonReaderException =>
          Left(
            NonEmptyVector.one(
              HistoricalPeriod.Problem.UnreadableJson(
                HistoricalPeriod.Malformed.lifted("the PeriodO dataset is not readable JSON")
              )
            )
          )
    document.flatMap { parsed =>
      val root = parsed.asObject
      val overlay = root.flatMap(_("histmersion")).flatMap(_.asObject)
      def strings(key: String): Vector[(String, String)] =
        overlay
          .flatMap(_(key))
          .flatMap(_.asObject)
          .map(_.fields.flatMap((name, value) => value.asString.map(name -> _)))
          .getOrElse(Vector.empty)
      val presets = strings("presets").map((id, region) =>
        val wire = PresetRegion.Wire.lifted(region)
        PresetRegion.fromWire(wire) match
          case Some(found) => Right(PresetsKey.lifted(id) -> found)
          case None        => Left(HistoricalPeriod.Problem.UnknownPreset(wire))
      )
      val presetProblems = presets.collect { case Left(problem) => problem }
      root.flatMap(_("authorities")).flatMap(_.asObject) match
        case None =>
          Left(
            NonEmptyVector.one(
              HistoricalPeriod.Problem.UnreadableJson(HistoricalPeriod.Malformed.lifted("no authorities object"))
            )
          )
        case Some(authorities) =>
          NonEmptyVector.from(presetProblems) match
            case Some(problems) => Left(problems)
            case None           =>
              val read = authorities.fields.map((id, value) => authority(HistoricalPeriod.Id.lifted(id), value, bounds))
              Right(
                PeriodoDataset(
                  authorities = read.map(_._1),
                  parents = strings("parents")
                    .map((key, value) => ParentsKey.lifted(key) -> ParentsValue.lifted(value))
                    .toMap,
                  skipped = read.flatMap(_._2),
                  presets = presets.collect { case Right(found) => found }.toMap,
                  version = overlay
                    .flatMap(_("version"))
                    .flatMap(_.asNumber)
                    .flatMap(_.toInt)
                    .map(number => Version.lifted(number))
                )
              )
    }

  private def authority(
      id: HistoricalPeriod.Id,
      value: Json,
      bounds: Bounds
  ): (PeriodoDataset.Authority, Vector[SkippedPeriod]) =
    val source = value.asObject.flatMap(_("source")).flatMap(_.asObject)
    def textAt(fields: Option[JsonObject], key: String): Option[String] =
      fields.flatMap(_(key)).flatMap(_.asString)
    val title = textAt(source, "title")
      .orElse(textAt(source.flatMap(_("partOf")).flatMap(_.asObject), "title"))
      .getOrElse(id.shown)
    def yearAt(fields: Option[JsonObject]): Option[Year] =
      fields
        .flatMap(_("yearPublished"))
        .flatMap(value => value.asString.orElse(value.asNumber.map(_.value)))
        .flatMap(_.toIntOption)
        .flatMap(number => Year.lift.parsed(IsoYear.lifted(number.toLong)).toOption)
    val year = yearAt(source).orElse(yearAt(source.flatMap(_("partOf")).flatMap(_.asObject)))
    val definitions = value.asObject
      .flatMap(_("periods"))
      .flatMap(_.asObject)
      .map(_.fields.map((pid, node) => definition(HistoricalPeriod.Id.lifted(pid), node, bounds)))
      .getOrElse(Vector.empty)
    val (implausible, kept) = implausibleSpans(definitions.flatMap(_.toOption))
    (
      PeriodoDataset.Authority(id, HistoricalPeriod.Label.lifted(title), year, kept),
      definitions.flatMap(_.left.toOption) ++ implausible
    )

  private def implausibleSpans(
      definitions: Vector[PeriodoDataset.Definition]
  ): (Vector[SkippedPeriod], Vector[PeriodoDataset.Definition]) =
    val umbrellas = definitions.flatMap(_.broader).toSet
    def span(definition: PeriodoDataset.Definition): Long =
      definition.period.end.elapsedSince(definition.period.start)
    val judged = definitions.filterNot(definition => umbrellas.contains(definition.id))
    val verdicts = definitions.map { definition =>
      val others = judged.filter(other => other.id != definition.id && other.region == definition.region)
      val longest = others.map(span).maxOption.getOrElse(0L)
      val crossesEra = definition.period.start.isBeforeCommonEra && !definition.period.end.isBeforeCommonEra
      if !crossesEra || umbrellas.contains(definition.id) || others.size < minSiblings ||
        span(definition) < minImplausibleSpan || span(definition) <= spanFactor * longest
      then Right(definition)
      else
        Left(
          SkippedPeriod(
            definition.id,
            definition.label,
            SkippedPeriod.Reason.ImplausibleSpan,
            SkippedPeriod.Detail.lifted(
              s"spans ${span(definition)} years (${definition.period.start} → ${definition.period.end}), more than " +
                s"$spanFactor× the longest other ${definition.region.fold("unlocated")(_.shown)} period of its authority ($longest years)"
            )
          )
        )
    }
    (verdicts.flatMap(_.left.toOption), verdicts.flatMap(_.toOption))

  private def definition(
      id: HistoricalPeriod.Id,
      value: Json,
      bounds: Bounds
  ): Either[SkippedPeriod, PeriodoDataset.Definition] =
    val fields = value.asObject
    def textAt(key: String): Option[String] = fields.flatMap(_(key)).flatMap(_.asString)
    val own = textAt("label").map(_.trim).filter(_.nonEmpty)
    val english = textAt("languageTag").exists(_.toLowerCase(Locale.ROOT).startsWith("en"))
    val label = (if english then own else None)
      .orElse(
        fields
          .flatMap(_("localizedLabels"))
          .flatMap(_.asObject)
          .flatMap(_("en"))
          .flatMap(_.asArray)
          .flatMap(_.headOption)
          .flatMap(_.asString)
          .map(_.trim)
          .filter(_.nonEmpty)
      )
      .orElse(own)
      .getOrElse(id.shown)
    def literal(node: Option[Json]): Option[String] =
      node.flatMap(node => node.asString.orElse(node.asNumber.map(_.value)))
    def bound(container: Option[JsonObject], outer: String): Option[Long] =
      val in = container.flatMap(_("in")).flatMap(_.asObject)
      literal(in.flatMap(_("year")))
        .orElse(literal(in.flatMap(_(outer))))
        .flatMap(_.trim.toLongOption)
        .map(number => if number <= 0L then number - 1L else number)
    val start = bound(fields.flatMap(_("start")).flatMap(_.asObject), "earliestYear")
    val stop = bound(fields.flatMap(_("stop")).flatMap(_.asObject), "latestYear")
    val region = textAt("spatialCoverageDescription").map(_.trim).filter(_.nonEmpty).orElse {
      val labels = fields
        .flatMap(_("spatialCoverage"))
        .flatMap(_.asArray)
        .toVector
        .flatten
        .flatMap(element => element.asObject.flatMap(_("label")).flatMap(_.asString))
        .map(_.trim)
        .filter(_.nonEmpty)
      Option.when(labels.nonEmpty)(labels.mkString(", "))
    }
    def skip(reason: SkippedPeriod.Reason, detail: String): Either[SkippedPeriod, PeriodoDataset.Definition] =
      Left(
        SkippedPeriod(
          id,
          HistoricalPeriod.Label.lifted(label),
          reason,
          SkippedPeriod.Detail.lifted(detail)
        )
      )
    val minRaw = bounds.minYear.rawValue
    val maxRaw = bounds.maxYear.rawValue
    def outside(year: Long): Boolean = year > maxRaw || year < minRaw
    def yearOf(raw: Long): Option[Year] = Year.lift.parsed(IsoYear.lifted(raw)).toOption
    (start, stop) match
      case (Some(from), Some(to)) if outside(from) || outside(to) =>
        skip(SkippedPeriod.Reason.OutOfRange, s"$from → $to lies outside ${bounds.minYear}..${bounds.maxYear}")
      case (Some(from), Some(to)) =>
        (yearOf(from), yearOf(to)) match
          case (Some(fromYear), Some(toYear)) =>
            if fromYear.follows(toYear) then
              skip(SkippedPeriod.Reason.EndsBeforeStart, s"starts after it ends ($fromYear > $toYear)")
            else
              Period
                .from(start = fromYear, end = toYear)
                .fold(
                  _ => skip(SkippedPeriod.Reason.EndsBeforeStart, s"starts after it ends ($fromYear > $toYear)"),
                  spanned =>
                    Right(
                      PeriodoDataset.Definition(
                        id,
                        HistoricalPeriod.Label.lifted(label),
                        spanned,
                        region.map(HistoricalPeriod.Region.lifted(_)),
                        textAt("broader").map(HistoricalPeriod.Id.lifted(_))
                      )
                    )
                )
          case _ =>
            skip(SkippedPeriod.Reason.NoSpan, "no readable start or stop year")
      case _ =>
        skip(SkippedPeriod.Reason.NoSpan, "no readable start or stop year")

  private[periods] def isoYear(raw: String): Option[Year] =
    raw.trim.toLongOption.flatMap(number =>
      Year.lift.parsed(IsoYear.lifted(if number <= 0L then number - 1L else number)).toOption
    )

  private[catalogue] def toPeriods(
      dataset: PeriodoDataset,
      existing: Map[HistoricalPeriod.Id, Option[HistoricalPeriod.Id]],
      roots: Boolean
  ): Vector[HistoricalPeriod] =
    val definitions = dataset.authorities.flatMap(authority => authority.periods.map(authority -> _))
    val ids = definitions.map(_._2.id).toSet
    val authorityRoots =
      if !roots then Vector.empty
      else
        dataset.authorities.filter(_.periods.nonEmpty).flatMap { authority =>
          Period
            .from(start = authority.periods.map(_.period.start).min, end = authority.periods.map(_.period.end).max)
            .toOption
            .map { span =>
              HistoricalPeriod(
                id = authority.id,
                label = authority.title,
                authority = Some(HistoricalPeriod.Authority.lifted(s"PeriodO ${authority.id.shown}")),
                period = span,
                region = None,
                parentId = existing.get(authority.id).flatten,
                preset = None
              )
            }
        }
    val rows = definitions.map { (authority, definition) =>
      val parent = dataset.parents
        .get(ParentsKey.lifted(definition.id.shown))
        .map(value => HistoricalPeriod.Id.lifted(value.shown))
        .filter(ids.contains) match
        case curated @ Some(_) => curated
        case None              =>
          val own = definition.broader.filter(ids.contains).orElse(Option.when(roots)(authority.id))
          if curated(dataset) then own else existing.getOrElse(definition.id, own)
      HistoricalPeriod(
        id = definition.id,
        label = definition.label,
        authority = Some(authority.cite(definition.id)),
        period = definition.period,
        region = definition.region,
        parentId = parent.filter(_ != definition.id),
        preset = dataset.presets.get(PresetsKey.lifted(definition.id.shown))
      )
    }
    parentsFirst(authorityRoots ++ rows)

  private[periods] def parentsFirst(rows: Vector[HistoricalPeriod]): Vector[HistoricalPeriod] =
    val byId = rows.map(row => row.id -> row).toMap
    def visit(
        row: HistoricalPeriod,
        path: Set[HistoricalPeriod.Id],
        out: Vector[HistoricalPeriod]
    ): Vector[HistoricalPeriod] =
      if out.exists(_.id == row.id) then out
      else
        row.parentId.flatMap(byId.get) match
          case Some(parent) if path.contains(parent.id) =>
            out :+ row.modify(_.parentId).setTo(None)
          case Some(parent) =>
            val visited = visit(parent, path + row.id, out)
            if visited.exists(_.id == row.id) then visited else visited :+ row
          case None => out :+ row
    @tailrec def loop(rest: Vector[HistoricalPeriod], out: Vector[HistoricalPeriod]): Vector[HistoricalPeriod] =
      rest match
        case row +: tail => loop(rest = tail, out = visit(row, Set(row.id), out))
        case _           => out
    loop(rest = rows, out = Vector.empty)

  private[catalogue] def skippedListedCount: Int = 50

  final case class Authority(
      id: HistoricalPeriod.Id,
      title: HistoricalPeriod.Label,
      year: Option[Year],
      periods: Vector[PeriodoDataset.Definition]
  ):
    def cite(periodId: HistoricalPeriod.Id): HistoricalPeriod.Authority =
      HistoricalPeriod.Authority.lifted(
        s"PeriodO $periodId · ${title.shown}${year.fold("")(year => s" ($year)")}"
      )

  final case class Definition(
      id: HistoricalPeriod.Id,
      label: HistoricalPeriod.Label,
      period: Period,
      region: Option[HistoricalPeriod.Region],
      broader: Option[HistoricalPeriod.Id]
  )
