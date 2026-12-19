package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.gazetteer.Gazetteer.{GazRecord, SourceInfo, SourceKey}
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.Newtype
import util.data.exchange.Carried
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

trait GazetteerService:
  def sources(files: Gazetteer.Files)(using Granted.CatalogueRead): Either[Problems, Vector[SourceInfo]]
  def beginImport(source: SourceKey, apply: GazetteerService.LoadApply)(using
      Granted.CatalogueWrite
  ): Either[Problems, Unit]
  def importBatch(
      source: SourceKey,
      version: Gazetteer.LoadCounts.Version,
      records: Vector[GazRecord],
      apply: GazetteerService.LoadApply
  )(using Creator)(using Granted.CatalogueWrite): Either[Problems, Gazetteer.LoadCounts]
  def prunePointAreas(
      source: SourceKey,
      kinds: Set[Gazetteer.PointAreaKinds],
      batchSize: GazetteerService.BatchSize,
      apply: GazetteerService.LoadApply
  )(using
      Granted.CatalogueWrite
  ): Either[Problems, Gazetteer.Count]
  def sweepImport(source: SourceKey, version: Gazetteer.LoadCounts.Version, apply: GazetteerService.LoadApply)(using
      Granted.CatalogueWrite
  ): Either[Problems, Gazetteer.LoadCounts]
  def recordSource(stored: GazetteerService.StoredSource)(using
      Granted.CatalogueWrite
  ): Either[Problems, Unit]
  def importText(
      kind: Option[Place.Kind],
      dataset: GazetteerService.Dataset,
      records: Vector[GazRecord]
  )(using Creator)(using Granted.CatalogueWrite): Either[Problems, Gazetteer.ImportResult]
  def rebuild(toleranceKm: GazetteerService.ToleranceKm)(using
      Granted.CatalogueWrite
  ): Either[Problems, Gazetteer.RebuildResult]
  def importRelations(source: SourceKey, records: Vector[GazRecord], apply: GazetteerService.LoadApply)(using
      Granted.CatalogueWrite
  ): Either[Problems, Gazetteer.ImportResult]
  def buildHierarchy()(using Granted.CatalogueWrite): Either[Problems, Gazetteer.HierarchyResult]
  def geocode(
      name: Geocode.Attempt.Name,
      hint: Geocode.KindHint,
      at: Option[Place.Period],
      placeholderMin: Geocode.PlaceholderMin
  )(using Granted.CatalogueRead): Either[Problems, Option[Geocode.Resolution]]
  def replaceLand(geometries: Vector[Gazetteer.GazGeometry.GeoJson.Text])(using
      Granted.CatalogueWrite
  ): Either[Problems, Gazetteer.Count]
  def reclip()(using Granted.CatalogueWrite): Either[Problems, Gazetteer.Count]
  def siteTypesPending()(using Granted.CatalogueRead): Either[Problems, Gazetteer.Count]
  def seedVersion(name: GazetteerService.SeedName)(using
      Granted.CatalogueRead
  ): Either[Problems, Option[GazetteerService.SeedVersion]]
  def setSeedVersion(name: GazetteerService.SeedName, version: GazetteerService.SeedVersion)(using
      Granted.CatalogueWrite
  ): Either[Problems, Unit]

object GazetteerService:
  enum LoadApply derives CanEqual:
    case Apply, DryRun
  object LoadApply:
    type Applies = Applies.T
    object Applies extends Newtype[Boolean, Pure]:
      private[gazetteer] def lifted(raw: Boolean): Applies = carry(raw)
      private[gazetteer] def rawOf(value: Applies.T): Boolean = unwrap(value)
    extension (apply: LoadApply) def applies: Applies = Applies.lifted(apply == LoadApply.Apply)

  enum Dataset derives CanEqual:
    case Seed, Local
  object Dataset:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Wire = carry(raw)
      private[gazetteer] def rawOf(value: Wire.T): String = unwrap(value)
    def wireOf(dataset: Dataset): Wire = dataset match
      case Dataset.Seed  => Wire.lifted("seed")
      case Dataset.Local => Wire.lifted("local")

  final case class StoredSource(
      key: SourceKey,
      kind: Gazetteer.Kind,
      title: Gazetteer.SourceInfo.Title,
      version: Gazetteer.SourceInfo.ImportedVersion,
      sha256: Gazetteer.Extract.Sha256,
      file: Gazetteer.SourceInfo.File,
      url: Option[Gazetteer.Extract.Url],
      licence: Option[Gazetteer.SourceInfo.Licence],
      citation: Option[Gazetteer.SourceInfo.Citation],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      places: Gazetteer.Count,
      names: Gazetteer.Count,
      links: Gazetteer.Count,
      importedAt: Gazetteer.SourceInfo.ImportedAt
  )

  type SeedName = SeedName.T
  object SeedName extends Newtype[String, Pure]:
    private[gazetteer] def lifted(raw: String): SeedName = carry(raw)
    private[gazetteer] def rawOf(value: SeedName.T): String = unwrap(value)

  type SeedVersion = SeedVersion.T
  object SeedVersion extends Newtype[Int, Pure]:
    private[gazetteer] def lifted(raw: Int): SeedVersion = carry(raw)
    private[gazetteer] def rawOf(value: SeedVersion.T): Int = unwrap(value)

  type ToleranceKm = ToleranceKm.T
  object ToleranceKm extends Newtype[Double, Pure]:
    private[gazetteer] def lifted(raw: Double): ToleranceKm = carry(raw)
    private[gazetteer] def rawOf(value: ToleranceKm.T): Double = unwrap(value)

  type BatchSize = BatchSize.T
  object BatchSize extends Newtype[Int, Pure]:
    private[gazetteer] def lifted(raw: Int): BatchSize = carry(raw)
    private[gazetteer] def rawOf(value: BatchSize.T): Int = unwrap(value)

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownSource(unknown: Problem.Text, available: Vector[Problem.Text])
    case ExtractMissing(
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version,
        file: Gazetteer.Extract.File,
        at: Gazetteer.Files.Where,
        sha256: Gazetteer.Extract.Sha256,
        bytes: Gazetteer.Count,
        setting: Problem.Text,
        env: Problem.Text
    )
    case MalformedManifest(at: Gazetteer.Files.Where, damage: Problem.Text)
    case UnreadablePath(at: Gazetteer.Files.Where, damage: Problem.Text)
    case FetchRefused(url: Gazetteer.Extract.Url, at: Gazetteer.Files.Where)
    case FetchFailed(url: Gazetteer.Extract.Url, at: Gazetteer.Files.Where, damage: Problem.Text)

    def outcome: Outcome = this match
      case UnknownSource(_, _)                    => Outcome.Usage
      case ExtractMissing(_, _, _, _, _, _, _, _) => Outcome.Usage
      case MalformedManifest(_, _)                => Outcome.Usage
      case UnreadablePath(_, _)                   => Outcome.Usage
      case FetchRefused(_, _)                     => Outcome.Usage
      case FetchFailed(_, _, _)                   => Outcome.Usage

  object Problem:
    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[gazetteer] def lifted(raw: String): Text = carry(raw)
      private[gazetteer] def rawOf(value: Text.T): String = unwrap(value)

  trait Repository:
    def storedSources(using ReadTx): Either[Problems, Vector[StoredSource]]
    def recordSource(stored: StoredSource)(using WriteTx): Either[Problems, Unit]
    def beginDryRun(apply: LoadApply)(using WriteTx): Either[Problems, Unit]
    def endDryRun(apply: LoadApply)(using WriteTx): Either[Problems, Unit]
    def beginImport(source: SourceKey)(using WriteTx): Either[Problems, Unit]
    def linkedMatches(identifiers: Vector[Gazetteer.ExternalId])(using
        ReadTx
    ): Either[Problems, Vector[(Gazetteer.ExternalId, Gazetteer.Match)]]
    def storedPlaces(placeIds: Vector[Place.Id], source: SourceKey, refs: Vector[Gazetteer.GazRecord.Ref])(using
        ReadTx
    ): Either[Problems, Vector[GazetteerService.StoredPlace]]
    def pruneCandidates(source: SourceKey, kinds: Set[Gazetteer.PointAreaKinds])(using
        ReadTx
    ): Either[Problems, Vector[Place.Id]]
    def pinnedByAttestations(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Set[Place.Id]]
    def deleteImportedPlaces(ids: Vector[Place.Id], source: SourceKey)(using WriteTx): Either[Problems, Gazetteer.Count]
    def deleteImportedRows(source: SourceKey, refs: Vector[Gazetteer.GazRecord.Ref])(using
        WriteTx
    ): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)]
    def writeImportedPlaces(
        rows: Vector[(GazRecord, Place.Id)],
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version,
        windowYears: Gazetteer.WindowYears
    )(using WriteTx)(using Creator): Either[Problems, (Gazetteer.Count, Gazetteer.Count)]
    def writeImportedNames(
        rows: Vector[(GazRecord, Place.Id)],
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version
    )(using
        WriteTx
    ): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)]
    def writeImportedLinks(
        rows: Vector[(GazRecord, Place.Id)],
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version
    )(using
        WriteTx
    ): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)]
    def writeImportedDescriptions(
        rows: Vector[(GazRecord, Place.Id)],
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version
    )(using
        WriteTx
    ): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)]
    def recordSeen(records: Vector[GazRecord])(using WriteTx): Either[Problems, Unit]
    def sweepImport(source: SourceKey, apply: LoadApply)(using WriteTx): Either[Problems, Gazetteer.LoadCounts]
    def suppressedIds(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Set[Place.Id]]
    def upsertTextPlaces(rows: Vector[(GazRecord, Place.Id)], dataset: Dataset)(using
        WriteTx
    )(using
        Creator
    ): Either[Problems, Unit]
    def linkSeedIds(ids: Vector[Place.Id])(using WriteTx): Either[Problems, Unit]
    def deleteTextNamesAndRelations(ids: Vector[Place.Id])(using WriteTx): Either[Problems, Unit]
    def insertTextNames(names: Vector[(Place.Id, Gazetteer.GazName)])(using WriteTx): Either[Problems, Unit]
    def insertTextRelations(relations: Vector[Place.Relation])(using WriteTx): Either[Problems, Unit]
    def deleteRelations(ids: Vector[Place.Id])(using WriteTx): Either[Problems, Unit]
    def existingPlaceIds(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Set[Place.Id]]
    def rebuildFindings(toleranceKm: ToleranceKm)(using WriteTx): Either[Problems, Gazetteer.RebuildResult]
    def buildHierarchy(using WriteTx): Either[Problems, Gazetteer.HierarchyResult]
    def geocodeCandidates(key: Geocode.Key, within: Option[Place.Id])(using
        ReadTx
    ): Either[Problems, Vector[Geocode.Candidate]]
    def geocodeCandidatesOf(keys: Set[Geocode.Key])(using
        ReadTx
    ): Either[Problems, Map[Geocode.Key, Vector[Geocode.Candidate]]] =
      keys.toVector.foldLeft[Either[Problems, Map[Geocode.Key, Vector[Geocode.Candidate]]]](Right(Map.empty))(
        (done, key) =>
          done.flatMap(found => geocodeCandidates(key, None).map(candidates => found + (key -> candidates)))
      )
    def geocodeCandidatesWithin(pairs: Set[(Geocode.Key, Place.Id)])(using
        ReadTx
    ): Either[Problems, Map[(Geocode.Key, Place.Id), Vector[Geocode.Candidate]]] =
      pairs.toVector.foldLeft[Either[Problems, Map[(Geocode.Key, Place.Id), Vector[Geocode.Candidate]]]](
        Right(Map.empty)
      )((done, pair) =>
        done.flatMap(found => geocodeCandidates(pair._1, Some(pair._2)).map(candidates => found + (pair -> candidates)))
      )
    def geocodeToward(
        placeId: Place.Id,
        box: (Geocode.CompassFraction, Geocode.CompassFraction, Geocode.CompassFraction, Geocode.CompassFraction)
    )(using
        ReadTx
    ): Either[Problems, Option[(Place.Lon, Place.Lat)]]
    def replaceLand(geometries: Vector[Gazetteer.GazGeometry.GeoJson.Text])(using
        WriteTx
    ): Either[Problems, Gazetteer.Count]
    def reclip()(using WriteTx): Either[Problems, Gazetteer.Count]
    def siteTypesPending(using ReadTx): Either[Problems, Gazetteer.Count]
    def seedVersion(name: SeedName)(using ReadTx): Either[Problems, Option[SeedVersion]]
    def setSeedVersion(name: SeedName, version: SeedVersion)(using WriteTx): Either[Problems, Unit]

  final case class StoredPlace(
      id: Place.Id,
      importSource: Option[Gazetteer.SourceInfo.Key],
      importRef: Option[Gazetteer.GazRecord.Ref]
  )

  def apply(transactor: Transactor, repository: Repository, site: GazetteerService.Site): GazetteerService =
    Implementation(transactor = transactor, repository = repository, site = site)

  final case class Site(
      placeholderMin: Geocode.PlaceholderMin,
      openStartWindowYears: Gazetteer.WindowYears,
      pointAreaKinds: Set[Gazetteer.PointAreaKinds],
      batch: BatchSize
  )

  final private class Implementation(transactor: Transactor, repository: Repository, site: Site)
      extends GazetteerService:
    def sources(files: Gazetteer.Files)(using grant: Granted.CatalogueRead): Either[Problems, Vector[SourceInfo]] =
      for
        stored <- transactor.read(repository.storedSources)
        listed <- GazetteerSources.list(files, stored)
      yield listed

    def beginImport(source: SourceKey, apply: LoadApply)(using grant: Granted.CatalogueWrite): Either[Problems, Unit] =
      transactor.write(repository.beginImport(source))

    def importBatch(
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version,
        records: Vector[GazRecord],
        apply: LoadApply
    )(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.LoadCounts] =
      transactor.write {
        for
          _ <- repository.beginDryRun(apply)
          counts <- GazetteerImport.batch(repository, source, version, records, site)
          _ <- repository.endDryRun(apply)
        yield counts
      }

    def prunePointAreas(
        source: SourceKey,
        kinds: Set[Gazetteer.PointAreaKinds],
        batchSize: BatchSize,
        apply: LoadApply
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.Count] =
      if !LoadApply.Applies.rawOf(apply.applies) then Right(Gazetteer.Count.lifted(0))
      else
        transactor.write {
          for
            ids <- repository.pruneCandidates(source, kinds)
            removed <- ids
              .grouped(BatchSize.rawOf(batchSize).max(1))
              .toVector
              .foldLeft(Right(Gazetteer.Count.lifted(0)): Either[Problems, Gazetteer.Count]) { (acc, chunk) =>
                acc.flatMap(n =>
                  repository
                    .deleteImportedPlaces(chunk, source)
                    .map(m => Gazetteer.Count.lifted(Gazetteer.Count.rawOf(n) + Gazetteer.Count.rawOf(m)))
                )
              }
          yield removed
        }

    def sweepImport(source: SourceKey, version: Gazetteer.LoadCounts.Version, apply: LoadApply)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.LoadCounts] =
      if LoadApply.Applies.rawOf(apply.applies) then
        transactor.write(
          repository
            .sweepImport(source, apply)
            .map(counts => counts.modify(_.source).setTo(source).modify(_.version).setTo(version))
        )
      else
        transactor
          .write {
            for
              _ <- repository.beginDryRun(apply)
              counts <- repository.sweepImport(source, apply)
              _ <- repository.endDryRun(apply)
            yield counts
          }
          .map(counts =>
            counts
              .modify(_.source)
              .setTo(source)
              .modify(_.version)
              .setTo(version)
              .modify(_.namesRemoved)
              .setTo(Gazetteer.Count.lifted(0))
              .modify(_.linksRemoved)
              .setTo(Gazetteer.Count.lifted(0))
              .modify(_.placesRemoved)
              .setTo(Gazetteer.Count.lifted(0))
              .modify(_.descriptionsRemoved)
              .setTo(Gazetteer.Count.lifted(0))
          )

    def recordSource(stored: StoredSource)(using grant: Granted.CatalogueWrite): Either[Problems, Unit] =
      transactor.write(repository.recordSource(stored))

    def importText(kind: Option[Place.Kind], dataset: Dataset, records: Vector[GazRecord])(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.ImportResult] =
      transactor.write(GazetteerImport.text(repository, kind, dataset, records))

    def rebuild(toleranceKm: ToleranceKm)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.RebuildResult] =
      transactor.write(repository.rebuildFindings(toleranceKm))

    def importRelations(source: SourceKey, records: Vector[GazRecord], apply: LoadApply)(using
        Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.ImportResult] =
      transactor.write {
        for
          stored <- repository.storedPlaces(records.map(_.placeId), source, records.map(_.ref))
          owned = stored.filter(_.importSource.contains(source)).map(_.id).toSet
          eligible =
            if apply == LoadApply.DryRun then
              records.filter(record => stored.find(_.id == record.placeId).forall(_.importSource.contains(source)))
            else records.filter(record => owned.contains(record.placeId))
          wanted = GazRecord.placeRelations(eligible)
          existing <- repository.existingPlaceIds(wanted.map(_.parentId).distinct)
          parents = if apply == LoadApply.DryRun then existing ++ records.map(_.placeId) else existing
          _ <- if apply == LoadApply.DryRun then Right(()) else repository.deleteRelations(owned.toVector)
          _ <-
            if apply == LoadApply.DryRun then Right(())
            else repository.insertTextRelations(wanted.filter(relation => parents.contains(relation.parentId)))
        yield Gazetteer.ImportResult.relations(wanted, parents)
      }

    def buildHierarchy()(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.HierarchyResult] =
      transactor.write(repository.buildHierarchy)

    def geocode(
        name: Geocode.Attempt.Name,
        hint: Geocode.KindHint,
        at: Option[Place.Period],
        placeholderMin: Geocode.PlaceholderMin
    )(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Option[Geocode.Resolution]] =
      transactor.read(Geocoding.resolve(repository, name, hint, at, placeholderMin))

    def replaceLand(geometries: Vector[Gazetteer.GazGeometry.GeoJson.Text])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.Count] =
      transactor.write(repository.replaceLand(geometries))

    def reclip()(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.Count] =
      transactor.write(repository.reclip())

    def siteTypesPending()(using grant: Granted.CatalogueRead): Either[Problems, Gazetteer.Count] =
      transactor.read(repository.siteTypesPending)

    def seedVersion(name: SeedName)(using grant: Granted.CatalogueRead): Either[Problems, Option[SeedVersion]] =
      transactor.read(repository.seedVersion(name))

    def setSeedVersion(name: SeedName, version: SeedVersion)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      transactor.write(repository.setSeedVersion(name, version))

  final class InMemory(state: SharedState[CatalogueState], site: Site, exchange: Option[Carried.Site] = None)
      extends GazetteerService:
    def sources(files: Gazetteer.Files)(using grant: Granted.CatalogueRead): Either[Problems, Vector[SourceInfo]] =
      GazetteerSources.list(files, Vector.empty)

    def beginImport(source: SourceKey, apply: LoadApply)(using grant: Granted.CatalogueWrite): Either[Problems, Unit] =
      state.joined {
        val _ = CatalogueState.updated(state)((st: CatalogueState) =>
          st.modify(_.seenRefs).using(_.updated(SourceInfo.Key.rawOf(source), Set.empty))
        )
        Right(())
      }

    def importBatch(
        source: SourceKey,
        version: Gazetteer.LoadCounts.Version,
        records: Vector[GazRecord],
        apply: LoadApply
    )(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.LoadCounts] =
      state.joined {
        Right(GazetteerImport.inMemoryBatch(state, source, version, records, apply, site))
      }

    def prunePointAreas(
        source: SourceKey,
        kinds: Set[Gazetteer.PointAreaKinds],
        batchSize: BatchSize,
        apply: LoadApply
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.Count] =
      state.joined {
        Right(Gazetteer.Count.lifted(0))
      }

    def sweepImport(source: SourceKey, version: Gazetteer.LoadCounts.Version, apply: LoadApply)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.LoadCounts] =
      state.joined {
        if !LoadApply.Applies.rawOf(apply.applies) then Right(Gazetteer.LoadCounts(source, version))
        else
          val key = SourceInfo.Key.rawOf(source)
          CatalogueState.changed(state) { (st: CatalogueState) =>
            val seen = st.seenRefs.getOrElse(key, Set.empty)
            val staleName = (n: Place.Name) =>
              Place.Name.ImportSource.rawOf(n.importSource) == key &&
                !seen.contains(Place.Name.ImportRef.rawOf(n.importRef))
            val staleLink = (l: Place.Link) =>
              Place.Link.ImportSource.rawOf(l.importSource) == key &&
                !seen.contains(Place.Link.ImportRef.rawOf(l.importRef))
            val staleDesc = (d: Place.Description) =>
              Place.Name.ImportSource.rawOf(d.importSource) == key &&
                !seen.contains(Place.Name.ImportRef.rawOf(d.importRef))
            val stalePlace = (p: Place) =>
              p.importSource.exists(s => Place.ImportSource.rawOf(s) == key) &&
                p.importRef.exists(r => !seen.contains(Place.ImportRef.rawOf(r)))
            val removedPlaces = st.places.collect { case (id, p) if stalePlace(p) => id }.toSet
            val names = st.names.filterNot(n => staleName(n) || removedPlaces.contains(n.placeId))
            val links = st.links.filterNot(l => staleLink(l) || removedPlaces.contains(l.placeId))
            val descs = st.descriptions.filterNot(d => staleDesc(d) || removedPlaces.contains(d.placeId))
            val places = st.places.filterNot((_, p) => stalePlace(p))
            val counts = Gazetteer.LoadCounts(
              source,
              version,
              namesRemoved = Gazetteer.Count.lifted((st.names.count(staleName)).toLong),
              linksRemoved = Gazetteer.Count.lifted(st.links.count(staleLink).toLong),
              placesRemoved = Gazetteer.Count.lifted(st.places.count((_, p) => stalePlace(p)).toLong),
              descriptionsRemoved = Gazetteer.Count.lifted(st.descriptions.count(staleDesc).toLong)
            )
            val swept = st
              .modify(_.names)
              .setTo(names)
              .modify(_.relations)
              .using(
                _.filterNot(relation =>
                  removedPlaces.contains(relation.childId) || removedPlaces.contains(relation.parentId)
                )
              )
              .modify(_.links)
              .setTo(links)
              .modify(_.descriptions)
              .setTo(descs)
              .modify(_.places)
              .setTo(places)
            Right((swept, counts))
          }
      }

    def recordSource(stored: StoredSource)(using grant: Granted.CatalogueWrite): Either[Problems, Unit] =
      state.joined {
        Right(())
      }

    def importText(kind: Option[Place.Kind], dataset: Dataset, records: Vector[GazRecord])(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.ImportResult] =
      state.joined {
        val result = GazetteerImport.inMemoryText(state, kind, dataset, records)
        val _ = CatalogueState.updated(state)(current =>
          current
            .modify(_.placePeriods)
            .using(periods =>
              records
                .filter(record => current.places.contains(record.placeId))
                .foldLeft(periods)((kept, record) => kept.updated(record.placeId, Some(record.span)))
            )
        )
        if dataset == Dataset.Local then
          val _ = CatalogueState.updated(state) { current =>
            current
              .modify(_.placeMarks)
              .using(marks =>
                exchange.fold(marks)(site =>
                  records
                    .map(_.placeId)
                    .distinct
                    .filter(current.places.contains)
                    .foldLeft(marks)((kept, id) =>
                      kept.updated(id, kept.get(id).fold(site.fresh(creator))(site.touched))
                    )
                )
              )
          }
        Right(result)
      }

    def rebuild(toleranceKm: ToleranceKm)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.RebuildResult] =
      state.joined {
        Right(GazetteerImport.inMemoryRebuild(state.get()))
      }

    def importRelations(source: SourceKey, records: Vector[GazRecord], apply: LoadApply)(using
        Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.ImportResult] =
      state.joined {
        val current = state.get()
        val asked = records.map(_.placeId).toSet
        val owned = current.places.values
          .filter(place =>
            asked.contains(place.id) && place.importSource.exists(value => SourceInfo.Key.lift.carried(value) == source)
          )
          .map(_.id)
          .toSet
        val eligible = if apply == LoadApply.DryRun then
          records.filter(record =>
            current.places
              .get(record.placeId)
              .forall(_.importSource.exists(value => SourceInfo.Key.lift.carried(value) == source))
          )
        else records.filter(record => owned.contains(record.placeId))
        val wanted = GazRecord.placeRelations(eligible)
        if apply == LoadApply.Apply then
          val _ = state.updateAndGet((st: CatalogueState) =>
            st.modify(_.relations)
              .using(existing =>
                (existing.filterNot(relation => owned.contains(relation.childId)) ++ wanted.filter(relation =>
                  st.places.contains(relation.parentId)
                )).distinctBy(relation => (relation.childId, relation.parentId, relation.kind))
              )
          )
        Right(
          Gazetteer.ImportResult.relations(
            wanted,
            if apply == LoadApply.DryRun then current.places.keySet ++ records.map(_.placeId) else current.places.keySet
          )
        )
      }

    def buildHierarchy()(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.HierarchyResult] =
      state.joined {
        CatalogueState.changed(state) { before =>
          GazetteerImport.inMemoryHierarchy(before).map { (after, result) =>
            val changed = after.relations.filterNot(before.relations.contains).map(_.childId).toSet
            val marked = after
              .modify(_.placeMarks)
              .using(marks =>
                exchange.fold(marks)(site =>
                  marks.map((id, mark) => id -> (if changed(id) then site.touched(mark) else mark))
                )
              )
            (marked, result)
          }
        }
      }

    def geocode(
        name: Geocode.Attempt.Name,
        hint: Geocode.KindHint,
        at: Option[Place.Period],
        placeholderMin: Geocode.PlaceholderMin
    )(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Option[Geocode.Resolution]] =
      Right(Geocoding.inMemoryResolve(state.get(), name, hint, at, placeholderMin))

    def replaceLand(geometries: Vector[Gazetteer.GazGeometry.GeoJson.Text])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Gazetteer.Count] =
      state.joined {
        Right(Gazetteer.Count.lifted(geometries.size.toLong))
      }

    def reclip()(using grant: Granted.CatalogueWrite): Either[Problems, Gazetteer.Count] =
      state.joined {
        Right(
          Gazetteer.Count.lifted(
            state.get().places.values.count(p => Place.Kind.rawOf(p.kind) == "polity" && p.geometry.isDefined).toLong
          )
        )
      }

    def siteTypesPending()(using grant: Granted.CatalogueRead): Either[Problems, Gazetteer.Count] =
      Right(
        Gazetteer.Count.lifted(0)
      )

    def seedVersion(name: SeedName)(using grant: Granted.CatalogueRead): Either[Problems, Option[SeedVersion]] =
      Right(state.get().seedVersions.get(SeedName.rawOf(name)).map(v => SeedVersion.lifted(v)))

    def setSeedVersion(name: SeedName, version: SeedVersion)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      state.joined {
        val _ = CatalogueState.updated(state)((st: CatalogueState) =>
          st.modify(_.seedVersions).using(_ + (SeedName.rawOf(name) -> SeedVersion.rawOf(version)))
        )
        Right(())
      }
