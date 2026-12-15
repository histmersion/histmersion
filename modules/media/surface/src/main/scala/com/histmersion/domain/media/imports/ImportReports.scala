package com.histmersion
package domain.media.imports

import api.media.imports.MediaImport
import domain.catalogue.places.PictureCategoryService
import domain.kernel.rights.Licence
import domain.media.assets.{Asset, DisplayedPicture}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers

import io.github.iltotore.iron.constraint.any.Pure

final class ImportReports(answers: Answers, samples: ImportReports.Samples):
  import ImportReports.*

  def report(
      request: MediaJobs.Request,
      parts: MediaJobs.Report,
      rule: MediaImporter.Rule,
      policy: LicencePolicy,
      context: CollectionImport.Context,
      pending: MediaImport.Count,
      batches: MediaImport.Count
  ): MediaImport.Report =
    val own = rule == MediaImporter.Rule.Own
    val decisions = parts.parts.flatMap(_.plan.decisions)
    val unique = if own then parts.parts.flatMap(_.plan.decisions.distinctBy(_.use.record.key)) else decisions
    val uses = if own then decisions.map(_.use) else parts.parts.flatMap(_.plan.kept.map(_.use))
    val records = parts.parts.flatMap(_.plan.decisions.map(_.use.record).distinctBy(_.key))
    val written = parts.parts.flatMap(_.written)
    val saved = written.flatMap(_.saved)
    val licences = parts.parts.flatMap(part =>
      part.plan.decisions
        .map(_.use.record)
        .distinctBy(_.key)
        .flatMap(record =>
          record.rights match
            case Left(_)       => if own then Vector.empty else Vector(("not open access", false))
            case Right(rights) =>
              Vector((rights.licence.id.fold("unknown")(_.shown), policy.admit(rights.licence).nonEmpty))
        )
    )
    val samples = parts.parts.flatMap(_.plan.kept).flatMap { accepted =>
      val use = accepted.use
      for
        basis <-
          if own then use.note.map(MediaImport.Text.lift.carried(_))
          else accepted.basis.map(MediaImport.Text.lift.carried(_))
        facts <- context.facts.get(use.target)
      yield MediaImport.Sample(
        targetType = text(use.target.word),
        targetId = MediaImport.Target.lift.carried(use.target.key),
        targetLabel = MediaImport.Text.lift.carried(facts.label),
        key = MediaImport.Text.lift.carried(use.record.key),
        title = MediaImport.Text.lift.carried(use.record.title),
        license = text(accepted.rights.licence.id.fold("")(_.shown)),
        basis = basis,
        url = MediaImport.Text.lift.carried(use.record.page)
      )
    }
    val rejections = unique.flatMap(decision =>
      decision.result.left.toOption.map(reason => rejected(reason, decision.use.record, request.query.provider, rule))
    ) ++ parts.parts.flatMap(_.found.notTaken.map(_.shown))
    MediaImport.Report(
      provider = MediaImport.Provider.lift.carried(request.query.provider),
      dryRun = if request.dryRun == CollectionImport.DryRun.Preview then MediaImport.DryRun(literal = true)
      else MediaImport.DryRun(literal = false),
      targets = count(parts.parts.map(_.found.asked.size).sum),
      items = if own then MediaImport.Count.lift.carried(CollectionImport.Read.total(parts.parts.map(_.found.read)))
      else count(records.size),
      statements = count(uses.size),
      files = count(if own then unique.size else parts.parts.map(_.plan.files.size).sum),
      byLicence = tallies(licences),
      byRole = tallies(uses.map(use => (use.role.word, true))),
      rejected = tallies(rejections.map(_ -> true)),
      stored = count(saved.count(_.change == Asset.Saved.Change.Inserted)),
      updated = count(saved.count(_.change == Asset.Saved.Change.Updated)),
      linked = count(written.flatMap(_.linked).count(_ == DisplayedPicture.Change.Inserted)),
      categories = count(written.flatMap(_.categories).count(_ == PictureCategoryService.Change.Added)),
      revoked = parts.parts
        .flatMap(_.revoked.map(_.use.record.key))
        .distinct
        .sortWith((a, b) => precedes(a = a.shown, b = b.shown))
        .map(MediaImport.Text.lift.carried(_)),
      failed = parts.parts.flatMap(_.failed).flatMap(failure).map(text),
      pending = pending,
      batches = batches,
      samples = Samples.take(this.samples, samples)
    )

  private def failure(value: CollectionImport.Failure): Vector[String] = value match
    case CollectionImport.Failure.Operation(key, problems) =>
      problems.toVector.map(problem => key.fold("")(key => s"${key.shown}: ") + answers.wire(problem).text.shown)
    case CollectionImport.Failure.Collection(about, problems) =>
      problems.toVector.map(problem => s"${about.shown}: ${answers.wire(problem).text.shown}")
    case CollectionImport.Failure.Uncompleted(key) =>
      Vector(s"${key.shown}: the collection did not complete the record")
    case CollectionImport.Failure.Rejected(key, reason) => Vector(s"${key.shown}: ${rejected(reason)}")

  private def rejected(
      reason: MediaImporter.Rejection,
      record: MediaRecord,
      provider: Asset.Provider,
      rule: MediaImporter.Rule
  ): String =
    reason match
      case MediaImporter.Rejection.Licence(_) =>
        val family = record.rights.toOption.fold("unknown")(rights => Licence.Family.wire(rights.licence.family).shown)
        if rule == MediaImporter.Rule.Own then s"licence $family not allowed for ${provider.shown}"
        else s"licence $family not allowed"
      case MediaImporter.Rejection.Withheld(reason) if rule != MediaImporter.Rule.Own =>
        s"${provider.shown} (rejected): ${reason.shown}"
      case MediaImporter.Rejection.Withheld(_) | MediaImporter.Rejection.Attribution(_) |
          MediaImporter.Rejection.Match(_) | MediaImporter.Rejection.MissingPlace(_) |
          MediaImporter.Rejection.ChangedKey(_) =>
        rejected(reason)

  private def rejected(reason: MediaImporter.Rejection): String = reason match
    case MediaImporter.Rejection.Withheld(reason)     => reason.shown
    case MediaImporter.Rejection.Attribution(problem) => answers.wire(problem).text.shown
    case MediaImporter.Rejection.Licence(key)         => s"licence no longer allowed for ${key.shown}"
    case MediaImporter.Rejection.Match(reason)        =>
      reason match
        case MediaMatch.Unmatched.NoPlace               => "no place on the record"
        case MediaMatch.Unmatched.NotOnMap              => "its place is not on the map"
        case MediaMatch.Unmatched.NotThisPlace          => "its place is not this one"
        case MediaMatch.Unmatched.Ambiguous             => "its place name is ambiguous on the map"
        case MediaMatch.Unmatched.AnotherPlace          => "names another place on the map"
        case MediaMatch.Unmatched.NoDates               => "no dates on the record"
        case MediaMatch.Unmatched.NoMapDate             => "no date on the map"
        case MediaMatch.Unmatched.NoPlacePeriod         => "the place has no period to compare"
        case MediaMatch.Unmatched.NoOverlap             => "its dates do not overlap the place's"
        case MediaMatch.Unmatched.IdAmbiguous           => "its place id is ambiguous on the map"
        case MediaMatch.Unmatched.IdAnother             => "its place id names another place on the map"
        case MediaMatch.Unmatched.MadeAfter(year)       => s"made after ${year.shown}"
        case MediaMatch.Unmatched.FinerAnother(field)   => s"its ${field.shown} names another place on the map"
        case MediaMatch.Unmatched.FinerAmbiguous(field) => s"its ${field.shown} name is ambiguous on the map"
    case MediaImporter.Rejection.MissingPlace(target) => s"no place '${target.key.shown}'"
    case MediaImporter.Rejection.ChangedKey(key)      => s"the completed record changed key '${key.shown}'"

object ImportReports:
  type Samples = Samples.T
  object Samples extends Newtype[Int, Pure]:
    private[imports] def take[A](limit: Samples, values: Vector[A]): Vector[A] = values.take(unwrap(limit).max(0))

  private def text(value: String): MediaImport.Text = MediaImport.Text.lift.carried(Line.of(value))
  private def count(value: Int): MediaImport.Count = MediaImport.Count.lift.carried(Number.of(value))

  private def tallies(values: Vector[(String, Boolean)]): Vector[MediaImport.Tally] =
    val counted = values.foldLeft(Map.empty[String, (Int, Boolean)]) { (counts, entry) =>
      val previous = counts.getOrElse(entry._1, (0, true))
      counts.updated(entry._1, (previous._1 + 1, previous._2 && entry._2))
    }
    counted.iterator
      .map { (key, entry) =>
        MediaImport.Tally(
          key = text(key),
          n = count(entry._1),
          allowed =
            if entry._2 then MediaImport.Flag(literal = true)
            else MediaImport.Flag(literal = false)
        )
      }
      .toVector
      .sortWith { (a, b) =>
        if a.n != b.n then summon[Ordering[MediaImport.Count]].gt(a.n, b.n)
        else precedes(a = a.key.shown, b = b.key.shown)
      }

  private def precedes(a: String, b: String): Boolean =
    val x = a.codePoints().toArray
    val y = b.codePoints().toArray
    x.iterator
      .zip(y.iterator)
      .find((left, right) => left != right)
      .fold(x.length < y.length)((left, right) => left < right)

  private object Line extends Newtype[String, Pure]:
    private[ImportReports] def of(value: String): T = carry(value)
  private object Number extends Newtype[Int, Pure]:
    private[ImportReports] def of(value: Int): T = carry(value)
