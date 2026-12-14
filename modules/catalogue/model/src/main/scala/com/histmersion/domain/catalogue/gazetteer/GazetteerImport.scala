package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.gazetteer.Gazetteer.{ExternalId, GazRecord, LinkScheme, LoadCounts, Match, SourceKey}
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

object GazetteerImport:
  private[gazetteer] def placeLang(lang: Gazetteer.GazName.Lang): Option[Place.Name.Lang] =
    Place.Name.Lang.stored(Gazetteer.GazName.Lang.rawOf(lang))

  enum Placement derives CanEqual:
    case Create(id: Place.Id)
    case Own(id: Place.Id)
    case Join(id: Place.Id)

    def placeId: Place.Id = this match
      case Create(id) => id
      case Own(id)    => id
      case Join(id)   => id

    private[gazetteer] def isJoin: Boolean = this match
      case Join(_)            => true
      case Create(_) | Own(_) => false

    private[gazetteer] def isCreate: Boolean = this match
      case Create(_)        => true
      case Own(_) | Join(_) => false

  def place(
      record: GazRecord,
      byOwn: Vector[Match],
      byLinks: Vector[Match],
      byId: Option[GazetteerService.StoredPlace],
      own: Option[GazetteerService.StoredPlace]
  ): (Placement, Option[Place.Id]) =
    Gazetteer.canonical(
      byOwn ++ byId.map(p => Match(p.id, p.importSource.map(Gazetteer.SourceInfo.Key.rawOf))).toVector ++
        own.map(p => Match(p.id, p.importSource.map(Gazetteer.SourceInfo.Key.rawOf))).toVector,
      byLinks = byLinks
    ) match
      case None                               => (Placement.Create(record.placeId), None)
      case Some(id) if own.exists(_.id == id) => (Placement.Own(id), None)
      case Some(id)                           => (Placement.Join(id), own.map(_.id).filter(_ != id))

  def batch(
      repository: GazetteerService.Repository,
      source: SourceKey,
      version: LoadCounts.Version,
      records: Vector[GazRecord],
      site: GazetteerService.Site
  )(using Creator)(using WriteTx): Either[Problems, LoadCounts] =
    val unique = records.distinctBy(r => Gazetteer.GazRecord.Ref.rawOf(r.ref))
    val duplicates = records
      .groupBy(r => Gazetteer.GazRecord.Ref.rawOf(r.ref))
      .toVector
      .filter(_._2.size > 1)
      .map((ref, _) => Gazetteer.Message.lifted(s"$ref: repeated"))
    if unique.isEmpty then Right(LoadCounts(source, version, skipped = duplicates))
    else
      for
        linkedRows <- repository.linkedMatches(unique.flatMap(Gazetteer.GazRecord.identifiers))
        stored <- repository.storedPlaces(unique.map(_.placeId).distinct, source, unique.map(_.ref))
        pinned <- repository.pinnedByAttestations(Vector.empty)
        counts <- writeDecided(repository, source, version, unique, linkedRows, stored, pinned, site)
      yield counts.modify(_.skipped).using(skipped => (duplicates ++ skipped).take(20))

  private def writeDecided(
      repository: GazetteerService.Repository,
      source: SourceKey,
      version: LoadCounts.Version,
      records: Vector[GazRecord],
      linkedRows: Vector[(Gazetteer.ExternalId, Match)],
      stored: Vector[GazetteerService.StoredPlace],
      pinned: Set[Place.Id],
      site: GazetteerService.Site
  )(using Creator)(using WriteTx): Either[Problems, LoadCounts] =
    val linked = linkedRows
      .groupBy(_._1)
      .map((id: Gazetteer.ExternalId, rows: Vector[(Gazetteer.ExternalId, Match)]) => id -> rows.map(_._2))
    val byId = stored.map(s => s.id -> s).toMap
    val own = stored.filter(_.importSource.contains(source)).flatMap(s => s.importRef.map(_ -> s)).toMap
    val areas = records.filter(r => Gazetteer.dropsPointArea(source, r, site.pointAreaKinds))
    val doomed: Set[Place.Id] =
      val ids = areas.flatMap(r => own.get(r.ref)).map(_.id).distinct
      ids.filterNot(pinned.contains).toSet
    val decided = records.map { r =>
      def at(k: Gazetteer.ExternalId) = linked.getOrElse(k, Vector.empty).filterNot(m => doomed.contains(m.placeId))
      val (placement, stale) = place(
        r,
        r.own.toVector.flatMap(at),
        r.links.flatMap(l => at(l.id)),
        byId.get(r.placeId).filterNot(s => doomed.contains(s.id)),
        own.get(r.ref).filterNot(s => doomed.contains(s.id))
      )
      if placement == Placement.Create(r.placeId) && Gazetteer.dropsPointArea(source, r, site.pointAreaKinds) then
        Left((r, stale.toVector))
      else Right((r, placement, stale))
    }
    val placed = decided.collect { case Right(x) => x }
    val dropped = decided.collect { case Left(x) => x }
    val removed = (placed.flatMap(_._3) ++ dropped.flatMap(_._2) ++ doomed.toVector).distinct
    def c(n: Long): Gazetteer.Count = Gazetteer.Count.lifted(n)
    for
      gone <-
        if removed.isEmpty then Right(Gazetteer.Count.lifted(0)) else repository.deleteImportedPlaces(removed, source)
      droppedRows <-
        if dropped.isEmpty then Right((Gazetteer.Count.lifted(0), Gazetteer.Count.lifted(0), Gazetteer.Count.lifted(0)))
        else repository.deleteImportedRows(source, dropped.map(_._1.ref))
      (created, changed) <- repository.writeImportedPlaces(
        placed.collect { case (r, p: (Placement.Create | Placement.Own), _) => (r, p.placeId) },
        source,
        version,
        site.openStartWindowYears
      )
      (nAdd, nDel, nChg) <- repository.writeImportedNames(placed.map((r, p, _) => (r, p.placeId)), source, version)
      (lAdd, lDel, lChg) <- repository.writeImportedLinks(placed.map((r, p, _) => (r, p.placeId)), source, version)
      (dAdd, dDel, dChg) <- repository.writeImportedDescriptions(
        placed.map((r, p, _) => (r, p.placeId)),
        source,
        version
      )
      _ <- repository.recordSeen(records)
    yield LoadCounts(
      source = source,
      version = version,
      records = c(records.size.toLong),
      created = created,
      joined = c(placed.count(_._2.isJoin).toLong),
      placesChanged = changed,
      namesAdded = nAdd,
      namesRemoved = Gazetteer.Count.lifted(Gazetteer.Count.rawOf(nDel) + Gazetteer.Count.rawOf(droppedRows._1)),
      namesChanged = nChg,
      linksAdded = lAdd,
      linksRemoved = Gazetteer.Count.lifted(Gazetteer.Count.rawOf(lDel) + Gazetteer.Count.rawOf(droppedRows._2)),
      linksChanged = lChg,
      placesRemoved = Gazetteer.Count.lifted(Gazetteer.Count.rawOf(gone) + Gazetteer.Count.rawOf(droppedRows._3)),
      descriptionsAdded = dAdd,
      descriptionsRemoved = dDel,
      descriptionsChanged = dChg,
      pointAreasSkipped = c(dropped.size.toLong)
    )

  def text(
      repository: GazetteerService.Repository,
      kind: Option[Place.Kind],
      dataset: GazetteerService.Dataset,
      records: Vector[GazRecord]
  )(using Creator)(using WriteTx): Either[Problems, Gazetteer.ImportResult] =
    val effective =
      records.map(r => kind.fold(r)(k => r.modify(_.kind).setTo(Gazetteer.GazRecord.Kind.lifted(Place.Kind.rawOf(k)))))
    for
      skip <- repository.suppressedIds(records.map(_.placeId).distinct)
      batch = effective.filterNot(r => skip.contains(r.placeId))
      _ <- repository.upsertTextPlaces(batch.map(r => (r, r.placeId)), dataset)
      _ <- repository.linkSeedIds(batch.map(_.placeId).distinct)
      _ <- repository.deleteTextNamesAndRelations(batch.map(_.placeId).distinct)
      _ <- repository.insertTextNames(batch.flatMap(r => r.names.map(n => (r.placeId, n))))
      wanted = batch.flatMap(r =>
        r.relations.map(rel => Place.Relation(r.placeId, rel.parent, Place.Relation.Kind.lifted("part_of"), r.span)) ++
          r.links.flatMap(l =>
            l.relation match
              case Gazetteer.LinkMatch.IsPartOf =>
                ExternalId
                  .parse(ExternalId.Reference.lifted(ExternalId.Id.rawOf(l.id.externalId)))
                  .orElse(Some(l.id))
                  .map(e =>
                    Place.Relation(r.placeId, ExternalId.placeIdOf(e), Place.Relation.Kind.lifted("part_of"), r.span)
                  )
              case Gazetteer.LinkMatch.ExactMatch | Gazetteer.LinkMatch.CloseMatch | Gazetteer.LinkMatch.SeeAlso =>
                None
          )
      )
      existing <- repository.existingPlaceIds(wanted.map(_.parentId).distinct)
      (ok, dangling) = wanted.partition(r => existing.contains(r.parentId))
      _ <- repository.insertTextRelations(ok)
    yield Gazetteer.ImportResult(
      places = Gazetteer.Count.lifted(batch.map(_.placeId).distinct.size.toLong),
      names = Gazetteer.Count.lifted(batch.map(r => r.names.size.toLong).sum),
      relations = Gazetteer.Count.lifted(ok.size.toLong),
      failed = dangling
        .map(r =>
          Gazetteer.Message.lifted(s"${Place.Id.rawOf(r.childId)}: no such parent '${Place.Id.rawOf(r.parentId)}'")
        )
        .distinct
        .take(20)
    )

  def inMemoryBatch(
      state: AtomicReference[CatalogueState],
      source: SourceKey,
      version: LoadCounts.Version,
      records: Vector[GazRecord],
      apply: GazetteerService.LoadApply,
      site: GazetteerService.Site
  ): LoadCounts =
    val current = state.get()
    val key = Gazetteer.SourceInfo.Key.rawOf(source)
    val linked: Map[ExternalId, Vector[Match]] =
      current.links.toVector
        .flatMap { l =>
          LinkScheme.parse(LinkScheme.Wire.lifted(Place.Link.Scheme.rawOf(l.scheme))).map { scheme =>
            ExternalId(scheme, ExternalId.Id.lifted(Place.Link.ExternalId.rawOf(l.externalId))) ->
              Match(l.placeId, Some(Place.Link.ImportSource.rawOf(l.importSource)))
          }
        }
        .groupBy(_._1)
        .map((id: ExternalId, rows: Vector[(ExternalId, Match)]) => id -> rows.map(_._2))
    val stored = current.places.values.toVector.map(p =>
      GazetteerService.StoredPlace(
        p.id,
        p.importSource.map(v => Gazetteer.SourceInfo.Key.lifted(Place.ImportSource.rawOf(v))),
        p.importRef.map(v => Gazetteer.GazRecord.Ref.lifted(Place.ImportRef.rawOf(v)))
      )
    )
    val byId = stored.map(s => s.id -> s).toMap
    val own = stored.filter(_.importSource.contains(source)).flatMap(s => s.importRef.map(_ -> s)).toMap
    val areas = records.filter(r => Gazetteer.dropsPointArea(source, r, site.pointAreaKinds))
    val doomed = areas.flatMap(r => own.get(r.ref)).map(_.id).toSet
    val placements = records.map { r =>
      def at(k: Gazetteer.ExternalId) = linked.getOrElse(k, Vector.empty).filterNot(m => doomed.contains(m.placeId))
      val (placement, _) = place(
        r,
        r.own.toVector.flatMap(at),
        byLinks = r.links.flatMap(l => at(l.id)),
        byId.get(r.placeId).filterNot(s => doomed.contains(s.id)),
        own.get(r.ref).filterNot(s => doomed.contains(s.id))
      )
      (r, placement)
    }
    def geometryOf(r: GazRecord): Option[Place.Geometry] = r.geometry.map {
      case Gazetteer.GazGeometry.GeoJson(t) =>
        Place.Geometry.lifted(Gazetteer.GazGeometry.GeoJson.Text.rawOf(t))
      case Gazetteer.GazGeometry.Wkt(t) => Place.Geometry.lifted(Gazetteer.GazGeometry.Wkt.Text.rawOf(t))
    }
    def nameRowsOf(r: GazRecord, id: Place.Id): Vector[Place.Name] = r.names.map(n =>
      Place.Name(
        placeId = id,
        name = Place.Name.Value.lifted(Gazetteer.GazName.Name.rawOf(n.name)),
        lang = GazetteerImport.placeLang(n.lang),
        period = n.span,
        manual = Place.Name.Manual.lifted(raw = false),
        importSource = Place.Name.ImportSource.lifted(key),
        importRef = Place.Name.ImportRef.lifted(Gazetteer.GazRecord.Ref.rawOf(r.ref)),
        importVersion = Some(Place.Name.ImportVersion.lifted(LoadCounts.Version.rawOf(version))),
        citation = n.citation.map(c => Place.Name.Citation.lifted(Gazetteer.GazName.Citation.rawOf(c)))
      )
    )
    def linkRowsOf(r: GazRecord, id: Place.Id): Vector[Place.Link] = GazRecord
      .placeLinks(r)
      .map(l =>
        Place.Link(
          placeId = id,
          scheme = Place.Link.Scheme.lifted(Gazetteer.LinkScheme.Wire.rawOf(Gazetteer.LinkScheme.wireOf(l.id.scheme))),
          externalId = Place.Link.ExternalId.lifted(Gazetteer.ExternalId.Id.rawOf(l.id.externalId)),
          relation = Place.Link.Relation.lifted(Gazetteer.LinkMatch.Wire.rawOf(Gazetteer.LinkMatch.wireOf(l.relation))),
          importSource = Place.Link.ImportSource.lifted(key),
          importRef = Place.Link.ImportRef.lifted(Gazetteer.GazRecord.Ref.rawOf(r.ref)),
          importVersion = Some(Place.Link.ImportVersion.lifted(LoadCounts.Version.rawOf(version)))
        )
      )
    val created = placements.count { case (_, p) => p.isCreate }.toLong
    val joined = placements.count { case (_, p) => p.isJoin }.toLong
    val changed = placements.count { (r, p) =>
      p match
        case Placement.Own(id) =>
          val v = Gazetteer.validity(source, r.span, site.openStartWindowYears)
          current.places.get(id).exists { sp =>
            sp.label != Place.Label.lifted(Gazetteer.GazRecord.Label.rawOf(r.label)) ||
            sp.kind != Place.Kind.lifted(Gazetteer.GazRecord.Kind.rawOf(r.kind)) ||
            sp.geometry != geometryOf(r) ||
            sp.period != Place.Period(start = v.from, end = v.to) ||
            sp.source != r.source.map(s => Place.Source.lifted(Gazetteer.GazRecord.Source.rawOf(s))) ||
            sp.properties != r.properties
              .map(pp => Place.Properties.lifted(Gazetteer.GazRecord.Properties.rawOf(pp))) ||
            sp.importVersion != Some(Place.ImportVersion.lifted(LoadCounts.Version.rawOf(version))) ||
            sp.startUnknown != v.startUnknown
          }
        case Placement.Create(_) | Placement.Join(_) => false
    }.toLong
    val namesAdded = placements
      .map { (r, p) =>
        val rows = nameRowsOf(r, p.placeId)
        val before =
          current.names.count(n => n.placeId == p.placeId && Place.Name.ImportSource.rawOf(n.importSource) == key)
        (rows.size - math.min(before, rows.size)).max(0)
      }
      .sum
      .toLong
    val linksAdded = placements
      .map { (r, p) =>
        linkRowsOf(r, p.placeId).count(l =>
          !current.links.exists(m => m.placeId == l.placeId && m.scheme == l.scheme && m.externalId == l.externalId)
        )
      }
      .sum
      .toLong
    val placesRemoved = doomed.size.toLong
    if GazetteerService.LoadApply.Applies.rawOf(apply.applies) then
      val _ = CatalogueState.updated(state) { (st: CatalogueState) =>
        var next = st
        if doomed.nonEmpty then
          next = next
            .modify(_.places)
            .using(_.filterNot((id, _) => doomed.contains(id)))
            .modify(_.names)
            .using(_.filterNot(n => doomed.contains(n.placeId)))
            .modify(_.links)
            .using(_.filterNot(l => doomed.contains(l.placeId)))
        placements.foreach { (r, placement) =>
          placement match
            case Placement.Create(id) =>
              val v = Gazetteer.validity(source, r.span, site.openStartWindowYears)
              next = next
                .modify(_.places)
                .using(
                  _.updated(
                    id,
                    Place(
                      id = id,
                      label = Place.Label.lifted(Gazetteer.GazRecord.Label.rawOf(r.label)),
                      kind = Place.Kind.lifted(Gazetteer.GazRecord.Kind.rawOf(r.kind)),
                      geometry = geometryOf(r),
                      period = Place.Period(start = v.from, end = v.to),
                      source = r.source.map(s => Place.Source.lifted(Gazetteer.GazRecord.Source.rawOf(s))),
                      properties =
                        r.properties.map(pp => Place.Properties.lifted(Gazetteer.GazRecord.Properties.rawOf(pp))),
                      importSource = Some(Place.ImportSource.lifted(key)),
                      importRef = Some(Place.ImportRef.lifted(Gazetteer.GazRecord.Ref.rawOf(r.ref))),
                      importVersion = Some(Place.ImportVersion.lifted(LoadCounts.Version.rawOf(version))),
                      dataset = Some(Place.Dataset.lifted("seed")),
                      startUnknown = v.startUnknown
                    )
                  )
                )
            case Placement.Own(id) =>
              val validity = Gazetteer.validity(source, r.span, site.openStartWindowYears)
              next = next
                .modify(_.places)
                .using(places =>
                  places.get(id).fold(places) { stored =>
                    places.updated(
                      id,
                      stored
                        .modify(_.label)
                        .setTo(Place.Label.lifted(Gazetteer.GazRecord.Label.rawOf(r.label)))
                        .modify(_.kind)
                        .setTo(Place.Kind.lifted(Gazetteer.GazRecord.Kind.rawOf(r.kind)))
                        .modify(_.geometry)
                        .setTo(geometryOf(r))
                        .modify(_.period)
                        .setTo(Place.Period(start = validity.from, end = validity.to))
                        .modify(_.source)
                        .setTo(r.source.map(value => Place.Source.lifted(Gazetteer.GazRecord.Source.rawOf(value))))
                        .modify(_.properties)
                        .setTo(
                          r.properties
                            .map(value => Place.Properties.lifted(Gazetteer.GazRecord.Properties.rawOf(value)))
                        )
                        .modify(_.importVersion)
                        .setTo(Some(Place.ImportVersion.lifted(LoadCounts.Version.rawOf(version))))
                        .modify(_.startUnknown)
                        .setTo(validity.startUnknown)
                    )
                  }
                )
            case Placement.Join(_) => ()
        }
        placements.foreach { (r, placement) =>
          val id = placement.placeId
          val nameRows = nameRowsOf(r, id)
          next = next
            .modify(_.names)
            .using(ns =>
              ns.filterNot(n =>
                Place.Name.ImportSource.rawOf(n.importSource) == key &&
                  Place.Name.ImportRef.rawOf(n.importRef) == Gazetteer.GazRecord.Ref.rawOf(r.ref)
              ) ++ nameRows
            )
          val linkRows = linkRowsOf(r, id)
          next = next
            .modify(_.links)
            .using(ls =>
              (ls ++ linkRows).distinctBy(l =>
                (l.placeId, Place.Link.Scheme.rawOf(l.scheme), Place.Link.ExternalId.rawOf(l.externalId))
              )
            )
        }
        val refs = records.map(r => Gazetteer.GazRecord.Ref.rawOf(r.ref)).toSet
        next.modify(_.seenRefs).using(seen => seen.updated(key, seen.getOrElse(key, Set.empty) ++ refs))
      }
    LoadCounts(
      source = source,
      version = version,
      records = Gazetteer.Count.lifted(records.size.toLong),
      created = Gazetteer.Count.lifted(created),
      joined = Gazetteer.Count.lifted(joined),
      placesChanged = Gazetteer.Count.lifted(changed),
      namesAdded = Gazetteer.Count.lifted(namesAdded),
      linksAdded = Gazetteer.Count.lifted(linksAdded),
      placesRemoved = Gazetteer.Count.lifted(placesRemoved),
      pointAreasSkipped = Gazetteer.Count.lifted(areas.size.toLong)
    )

  def inMemoryText(
      state: AtomicReference[CatalogueState],
      kind: Option[Place.Kind],
      dataset: GazetteerService.Dataset,
      records: Vector[GazRecord]
  ): Gazetteer.ImportResult =
    val current = state.get()
    val skip = current.removals ++ current.aliases
      .filter((_, target) => !current.places.contains(target))
      .keys
      .map(a => Place.Id.lifted(Place.Alias.Alias.rawOf(a)))
    val batch = records.filterNot(r => skip.contains(r.placeId))
    val ids = batch.map(_.placeId).distinct
    val names = batch.flatMap(r => r.names.map(r.placeId -> _))
    val wanted = batch.flatMap(r =>
      r.relations.map(rel => Place.Relation(r.placeId, rel.parent, Place.Relation.Kind.lifted("part_of"), r.span)) ++
        r.links.flatMap(l =>
          l.relation match
            case Gazetteer.LinkMatch.IsPartOf =>
              ExternalId
                .parse(ExternalId.Reference.lifted(ExternalId.Id.rawOf(l.id.externalId)))
                .orElse(Some(l.id))
                .map(e =>
                  Place.Relation(r.placeId, ExternalId.placeIdOf(e), Place.Relation.Kind.lifted("part_of"), r.span)
                )
            case Gazetteer.LinkMatch.ExactMatch | Gazetteer.LinkMatch.CloseMatch | Gazetteer.LinkMatch.SeeAlso => None
        )
    )
    val existing = wanted.map(_.parentId).distinct.filter(id => current.places.contains(id) || ids.contains(id))
    val (ok, dangling) = wanted.partition(r => existing.contains(r.parentId))
    val _ = CatalogueState.updated(state) { (st: CatalogueState) =>
      var next = st
      ids.foreach { id =>
        val r = batch.find(_.placeId == id).get
        val geom = r.geometry.map {
          case Gazetteer.GazGeometry.GeoJson(t) => Place.Geometry.lifted(Gazetteer.GazGeometry.GeoJson.Text.rawOf(t))
          case Gazetteer.GazGeometry.Wkt(t)     => Place.Geometry.lifted(Gazetteer.GazGeometry.Wkt.Text.rawOf(t))
        }
        next = next
          .modify(_.places)
          .using(
            _.updated(
              id,
              Place(
                id = id,
                label = Place.Label.lifted(Gazetteer.GazRecord.Label.rawOf(r.label)),
                kind = kind.getOrElse(Place.Kind.lifted(Gazetteer.GazRecord.Kind.rawOf(r.kind))),
                geometry = geom,
                period = r.span,
                source = r.source.map(s => Place.Source.lifted(Gazetteer.GazRecord.Source.rawOf(s))),
                properties = r.properties.map(p => Place.Properties.lifted(Gazetteer.GazRecord.Properties.rawOf(p))),
                importSource = None,
                importRef = None,
                importVersion = None,
                dataset = Some(
                  Place.Dataset.lifted(GazetteerService.Dataset.Wire.rawOf(GazetteerService.Dataset.wireOf(dataset)))
                ),
                startUnknown = Place.StartUnknown.lifted(raw = false)
              )
            )
          )
      }
      next = next
        .modify(_.names)
        .using(
          _.filterNot(n =>
            ids.contains(n.placeId) && !Place.Name.Manual
              .rawOf(n.manual) && Place.Name.ImportSource.rawOf(n.importSource).isEmpty
          )
        )
        .modify(_.relations)
        .using(_.filterNot(r => ids.contains(r.childId)))
      next = next
        .modify(_.names)
        .using(
          _ ++ names.map((pid, n) =>
            Place.Name(
              placeId = pid,
              name = Place.Name.Value.lifted(Gazetteer.GazName.Name.rawOf(n.name)),
              lang = GazetteerImport.placeLang(n.lang),
              period = n.span,
              manual = Place.Name.Manual.lifted(false),
              importSource = Place.Name.ImportSource.lifted(""),
              importRef = Place.Name.ImportRef.lifted(""),
              importVersion = None,
              citation = n.citation.map(c => Place.Name.Citation.lifted(Gazetteer.GazName.Citation.rawOf(c)))
            )
          )
        )
      next.modify(_.relations).using(_ ++ ok)
    }
    Gazetteer.ImportResult(
      places = Gazetteer.Count.lifted(ids.size.toLong),
      names = Gazetteer.Count.lifted(names.size.toLong),
      relations = Gazetteer.Count.lifted(ok.size.toLong),
      failed = dangling
        .map(r =>
          Gazetteer.Message.lifted(s"${Place.Id.rawOf(r.childId)}: no such parent '${Place.Id.rawOf(r.parentId)}'")
        )
        .distinct
        .take(20)
    )

  def inMemoryRebuild(state: CatalogueState): Gazetteer.RebuildResult =
    val links = state.placements.size
    val located = state.placements.map(_._1).size
    Gazetteer.RebuildResult(
      links = Gazetteer.Count.lifted(links.toLong),
      byGeometry = Gazetteer.Count.lifted(links.toLong),
      byName = Gazetteer.Count.lifted(0),
      located = Gazetteer.Count.lifted(located.toLong),
      unlocated = Gazetteer.Count.lifted(0),
      places = Gazetteer.Count.lifted(state.places.size.toLong)
    )

  def inMemoryHierarchy(state: CatalogueState): Gazetteer.HierarchyResult =
    def isPolygon(g: Place.Geometry): Boolean = Place.Geometry.rawOf(g).contains("Polygon")
    def isPoint(g: Place.Geometry): Boolean = Place.Geometry.rawOf(g).contains("\"type\":\"Point\"")
    def boxOf(g: Place.Geometry): Option[(Double, Double, Double, Double)] =
      val numbers = """-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?""".r.findAllIn(Place.Geometry.rawOf(g)).map(_.toDouble).toVector
      if isPoint(g) then
        numbers.take(2) match
          case Vector(lon, lat) => Some((lon, lat, lon, lat))
          case _                => None
      else if numbers.size >= 4 then Some((numbers.min, numbers.min, numbers.max, numbers.max))
      else None
    val polygons = state.places.values.count(p => p.geometry.exists(isPolygon))
    val points = state.places.values.count(p => p.geometry.exists(isPoint))
    var edges = 0
    state.places.values.foreach { site =>
      site.geometry.filter(isPoint).foreach { sg =>
        val sbox = boxOf(sg)
        state.places.values.foreach { region =>
          val hit = region.id != site.id && region.geometry.exists(isPolygon) && {
            for
              rb <- boxOf(region.geometry.get)
              sb <- sbox
            yield sb._1 >= rb._1 && sb._2 >= rb._2 && sb._3 <= rb._3 && sb._4 <= rb._4
          }.getOrElse(false)
          if hit then edges += 1
        }
      }
    }
    Gazetteer.HierarchyResult(
      edgesCreated = Gazetteer.Count.lifted(edges.toLong),
      polygonPlaces = Gazetteer.Count.lifted(polygons.toLong),
      pointPlaces = Gazetteer.Count.lifted(points.toLong)
    )
