package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.time.Year
import util.database.SharedState

final class InMemoryPlaceServiceSuite extends PlaceServiceContract:
  private def place(id: Place.Id, label: String, kind: String, geom: String, period: Place.Period): Place =
    Place(
      id = id,
      label = Place.Label.lifted(label),
      kind = Place.Kind.lifted(kind),
      geometry = Some(Place.Geometry.lifted(geom)),
      period = period,
      source = None,
      properties = None,
      importSource = None
    )

  protected def withService[A](use: PlaceService => A, referrers: Referrers = Referrers.none): A =
    val state = seededState()
    use(
      PlaceService.InMemory(
        state,
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        referrers,
        candidates = PlaceServiceContract.candidates
      )
    )

  protected def withSourceReferrer[A](use: PlaceService => A): A =
    val state = seededState()
    use(
      PlaceService.InMemory(
        state,
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        Referrers(Vector(Place.SourceReferrer.inMemory(state))),
        candidates = PlaceServiceContract.candidates
      )
    )

  protected def withPlaces[A](extra: Vector[Place])(use: PlaceService => A): A =
    use(
      PlaceService.InMemory(
        seededState(extra),
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        Referrers.none,
        candidates = PlaceServiceContract.candidates
      )
    )

  private def seededState(extra: Vector[Place] = Vector.empty): SharedState[CatalogueState] = {
    val landGeom = """{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}"""
    val hillGeom = """{"type":"Point","coordinates":[34.6,40]}"""
    val land = place(id = landId, label = "Zzland", kind = "region", geom = landGeom, period = landPeriod)
    val hill = place(id = hillId, label = "Zzhill", kind = "site", geom = hillGeom, period = hillPeriod)
    val state = SharedState(
      CatalogueState(
        places = Map(
          landId -> land,
          hillId -> hill,
          dupId -> place(
            id = dupId,
            label = "Zzduplicate",
            kind = "site",
            geom = """{"type":"Point","coordinates":[37.21,38.11]}""",
            period = Place.Period(start = Some(Year(-1500L)), end = Some(Year(-1300L)))
          )
        ) ++ extra.map(p => p.id -> p),
        names = Vector(
          Place.Name(
            placeId = landId,
            name = Place.Name.Value.lifted("Zzland"),
            lang = Some(Place.Name.Lang("en")),
            period = Place.Period(start = None, end = None),
            manual = Place.Name.Manual.lifted(raw = false),
            importSource = Place.Name.ImportSource.lifted(""),
            importRef = Place.Name.ImportRef.lifted(""),
            importVersion = None,
            citation = None
          ),
          Place.Name(
            placeId = landId,
            name = Place.Name.Value.lifted("Zzlandia"),
            lang = Some(Place.Name.Lang("la")),
            period = Place.Period(start = None, end = None),
            manual = Place.Name.Manual.lifted(raw = false),
            importSource = Place.Name.ImportSource.lifted(""),
            importRef = Place.Name.ImportRef.lifted(""),
            importVersion = None,
            citation = None
          ),
          Place.Name(
            placeId = hillId,
            name = Place.Name.Value.lifted("Zzhill"),
            lang = Some(Place.Name.Lang("en")),
            period = Place.Period(start = None, end = None),
            manual = Place.Name.Manual.lifted(raw = false),
            importSource = Place.Name.ImportSource.lifted(""),
            importRef = Place.Name.ImportRef.lifted(""),
            importVersion = None,
            citation = None
          ),
          Place.Name(
            placeId = hillId,
            name = Place.Name.Value.lifted("Zzhill Höyük"),
            lang = Some(Place.Name.Lang("tr")),
            period = Place.Period(start = None, end = None),
            manual = Place.Name.Manual.lifted(raw = true),
            importSource = Place.Name.ImportSource.lifted(""),
            importRef = Place.Name.ImportRef.lifted(""),
            importVersion = None,
            citation = None
          )
        ),
        relations = Vector(
          Place.Relation(
            childId = hillId,
            parentId = landId,
            kind = Place.Relation.Kind.lifted("part_of"),
            period = Place.Period(start = None, end = None)
          )
        ),
        footprints = Vector(
          Place.Footprint(
            id = Place.Footprint.Id.lifted(101),
            placeId = hillId,
            role = Place.Footprint.Role.lifted("extent"),
            geometry = Some(Place.Geometry.lifted(hillGeom)),
            period = hillPeriod,
            certainty = Some(Place.Footprint.Certainty.lifted("approximate")),
            accuracyM = None,
            citekey = None
          )
        ),
        links = Vector(
          Place.Link(
            placeId = hillId,
            scheme = Place.Link.Scheme.lifted("wikidata"),
            externalId = Place.Link.ExternalId.lifted("Q42"),
            relation = Place.Link.Relation.lifted("close_match"),
            importSource = Place.Link.ImportSource.lifted(""),
            importRef = Place.Link.ImportRef.lifted(""),
            importVersion = None
          )
        ),
        overrides = Vector(
          Place.Override(
            placeId = hillId,
            kind = Some(Place.Kind.lifted("site")),
            period = Some(hillPeriod),
            reason = Some(Place.Override.Reason.lifted("a test override")),
            sourceKind = Place.Kind.lifted("site"),
            sourcePeriod = Place.Period(start = None, end = None),
            sourceStartUnknown = Place.Override.SourceStartUnknown.lifted(raw = false),
            point = None,
            sourceGeom = None
          )
        ),
        aliases = Map(
          Place.Alias.Alias.lifted("zz_old_hill") -> hillId,
          Place.Alias.Alias.lifted("zz_taken") -> landId
        ),
        removals = Set(goneId),
        placements = Set("zzf1" -> hillId),
        findings = Vector(
          FindingPlaces.Finding(
            FindingPlaces.Finding.Id("zzf1"),
            Some(Place.Name.Value("Zzhill")),
            Some(Place.Period(Some(Year(-1300L)), Some(Year(-1290L)))),
            None
          )
        ),
        types = Vector(
          Place.Type(
            placeId = hillId,
            typeLabel = Place.Type.TypeLabel.lifted("settlement"),
            period = hillPeriod,
            citekey = None
          )
        ),
        descriptions = Vector(
          Place.Description(
            placeId = hillId,
            lang = Some(Place.Name.Lang("en")),
            text = Place.Description.Text.lifted("A hilltop site"),
            importSource = Place.Name.ImportSource.lifted("local"),
            importRef = Place.Name.ImportRef.lifted("test"),
            importVersion = None
          )
        ),
        counts = Map(
          hillId -> Place.Entry.Counts(
            findings = Place.Hit.Findings.lifted(1),
            events = Place.Entry.Counts.Events.lifted(1),
            articles = Place.Entry.Counts.Articles.lifted(0),
            sources = Place.Entry.Counts.Sources.lifted(1)
          )
        )
      )
    )
    state
  }
