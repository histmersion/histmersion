package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.{Event, EventService}
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.kernel.time.Year

import com.augustnagro.magnum.{sql, Frag}
import hearth.kindlings.optics.syntax.*

object EvidenceSamples:
  def linkSettings: EventLinkService.Settings = EventLinkService.Settings(
    weights = weights,
    passageTimeoutMs = Passage.Source.Search.TimeoutMs.of(2000L)
  )

  def weights: EventMatcher.Weights = EventMatcher.Weights(
    km = EventMatcher.Weights.Km.lifted(150.0),
    years = EventMatcher.Weights.Years.lifted(100L),
    name = EventMatcher.Weights.Name.lifted(1.0),
    finding = EventMatcher.Weights.Finding.lifted(0.6),
    minScore = EventMatcher.Weights.MinScore.lifted(0.3),
    minNameChars = EventMatcher.Weights.MinNameChars.lifted(5),
    maxCandidates = EventMatcher.Weights.MaxCandidates.lifted(12),
    sourcesPerName = EventMatcher.Weights.SourcesPerName.lifted(50),
    nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit.lifted(500)
  )

  def proximity: EventService.Proximity = EventService.Proximity(
    linksKm = EventService.Tolerance.Km.lifted(150.0),
    linksYears = EventService.Tolerance.Years.lifted(100L),
    findingsLimit = EventService.Limit.lifted(3),
    leadsKm = EventService.Tolerance.Km.lifted(300.0),
    leadsYears = EventService.Tolerance.Years.lifted(100L)
  )

  def zzHill: Place = Place(
    id = Place.Id("zz_hill"),
    label = Place.Label("Zzhill"),
    kind = Place.Kind("site"),
    geometry = Some(Place.Geometry("""{"type":"Point","coordinates":[34.5,40.1]}"""))
  )

  def zzBattle: Event = Event(
    id = Event.Id("zz_battle"),
    label = Event.Label("Battle of Zzhill"),
    kind = Event.Kind("battle"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L))),
    historicity = Event.Historicity("attested"),
    placeId = Some(Place.Id("zz_hill")),
    parentId = None,
    description = Some(Event.Description("fought below the walls")),
    citekey = Some(Event.Citekey("zzhill1990_battle")),
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Attested,
    precision = Event.Precision.Precise,
    central = None,
    plusMinus = None,
    datingMethod = None,
    names = Vector.empty,
    catalogue = None,
    wikidata = None,
    geometry = None,
    creator = None,
    createdAt = None
  )

  def zzWar: Event = Event(
    id = Event.Id("zz_war"),
    label = Event.Label("The Zzmarch war"),
    kind = Event.Kind("war"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1320L)), notAfter = Some(Year(-1280L))),
    historicity = Event.Historicity("attested"),
    placeId = None,
    parentId = None,
    description = Some(Event.Description("a war of the march lords")),
    citekey = None,
    scale = Event.Scale.Regional,
    scaleStated = Event.ScaleStated.Stated,
    tier = Event.Tier.Catalogue,
    precision = Event.Precision.Precise,
    central = None,
    plusMinus = None,
    datingMethod = None,
    names = Vector.empty,
    catalogue = None,
    wikidata = None,
    geometry = Some(Event.Geometry("""{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}""")),
    creator = None,
    createdAt = None
  )

  def gvp: Event = Event(
    id = Event.Id("gvp_13879"),
    label = Event.Label("An eruption, named by a person"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L))),
    historicity = Event.Historicity("attested"),
    placeId = None,
    parentId = None,
    description = Some(Event.Description("edited")),
    citekey = None,
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Catalogue,
    precision = Event.Precision.Precise,
    central = Some(Event.Central(-1610L)),
    plusMinus = Some(Event.PlusMinus(14L)),
    datingMethod = Some(Event.DatingMethod("Isotopic: 14C (calibrated)")),
    names = Vector(Event.Names("Eruption of Santorini")),
    catalogue = Some(Event.Catalogue("gvp")),
    wikidata = None,
    geometry = Some(Event.Geometry("""{"type":"Point","coordinates":[25.4,36.4]}""")),
    creator = None,
    createdAt = None
  )

  def nearFinding: Event.FindingRef.Located = Event.FindingRef.Located(
    id = Event.FindingRef.Id.lifted("zzf_near"),
    citekey = Event.Citekey.lifted("zzvolc2004_ash"),
    claim = Event.FindingRef.Claim.lifted("near claim"),
    point = Some(Place.Point(lat = Place.Lat(40.1), lon = Place.Lon(34.5))),
    period = Place.Period(
      start = Year.lift.parsed(Event.RawYear.lifted(-1310L)).toOption,
      end = Year.lift.parsed(Event.RawYear.lifted(-1290L)).toOption
    )
  )

  def ashAttestation: Attestation = Attestation(
    id = Attestation.Id.lifted(1L),
    citekey = Event.Citekey.lifted("zzvolc2004_ash"),
    targetType = Attestation.TargetType.Event,
    targetId = Attestation.TargetId.lifted("zz_battle"),
    quote = Some(Attestation.Quote.lifted("fought below the walls"))
  )

  def hillAttestation: Attestation = Attestation(
    id = Attestation.Id.lifted(2L),
    citekey = Event.Citekey.lifted("zzhill1990_battle"),
    targetType = Attestation.TargetType.Place,
    targetId = Attestation.TargetId.lifted("zz_hill"),
    note = Some(Attestation.Note.lifted("the hill"))
  )

  def state: CatalogueState =
    CatalogueState.empty
      .modify(_.places)
      .setTo(Map(zzHill.id -> zzHill))
      .modify(_.events)
      .setTo(Map(zzBattle.id -> zzBattle, zzWar.id -> zzWar, gvp.id -> gvp))
      .modify(_.eventAliases)
      .setTo(Map("zz_ash" -> gvp.id))
      .modify(_.canonicalSources)
      .setTo(
        Map(
          "zzold_ash" -> Event.Citekey.lifted("zzvolc2004_ash"),
          "zzhill1990_battle" -> Event.Citekey.lifted("zzhill1990_battle"),
          "zzvolc2004_ash" -> Event.Citekey.lifted("zzvolc2004_ash")
        )
      )
      .modify(_.aliases)
      .setTo(Map(Place.Alias.Alias.lifted("zz_old_hill") -> zzHill.id))
      .modify(_.attestations)
      .setTo(Vector(ashAttestation, hillAttestation))
      .modify(_.lastAttestationId)
      .setTo(CatalogueState.LastAttestationId.counted(2L))
      .modify(_.eventFindings)
      .setTo(Vector(nearFinding))

  def filtered(filter: Event.Query.Filter): Option[Vector[Event.Citekey]] =
    Option.when(filter.q.isDefined)(Vector(Event.Citekey.lifted("zzvolc2004_ash")))

  def sourceFilter: Event.Query.SourceFilter = new Event.Query.SourceFilter:
    def sourceKeys(filter: Event.Query.Filter, scope: Place.Scope)(using
        ReadTx
    ): Either[Problems, Option[Vector[Event.Citekey]]] = Right(filtered(filter))

  def creatorJson: String = """{"kind": "manual", "surface": "rest"}"""

  def seed: Vector[Frag] = Vector(
    sql"""INSERT INTO places (id, label, kind, geom, dataset, creator)
          VALUES ('zz_hill', 'Zzhill', 'site', ST_SetSRID(ST_GeomFromGeoJSON('{"type":"Point","coordinates":[34.5,40.1]}'), 4326), 'local', $creatorJson::jsonb)""",
    sql"""INSERT INTO sources (citekey, title, year, tags, creator) VALUES
          ('zzhill1990_battle', 'Battle of Zzhill, 1290 BCE', 1990, '{oracle}', $creatorJson::jsonb),
          ('zzvolc2004_ash', 'Ash over Zzport', 2004, '{oracle}', $creatorJson::jsonb)""",
    sql"INSERT INTO source_aliases (alias, citekey) VALUES ('zzold_ash', 'zzvolc2004_ash')",
    sql"INSERT INTO place_aliases (alias, place_id) VALUES ('zz_old_hill', 'zz_hill')",
    sql"""INSERT INTO events (id, label, kind, not_before, not_after, historicity, place_id, description, citekey, scale, creator) VALUES
          ('zz_battle', 'Battle of Zzhill', 'battle', -1310, -1290, 'attested', 'zz_hill', 'fought below the walls', 'zzhill1990_battle', 'local', $creatorJson::jsonb),
          ('zz_war', 'The Zzmarch war', 'war', -1320, -1280, 'attested', NULL, 'a war of the march lords', NULL, 'regional', $creatorJson::jsonb),
          ('gvp_13879', 'An eruption, named by a person', 'eruption', -1624, -1596, 'attested', NULL, 'edited', NULL, 'local', $creatorJson::jsonb)""",
    sql"""UPDATE events SET geom = ST_SetSRID(ST_GeomFromGeoJSON('{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}'), 4326) WHERE id = 'zz_war'""",
    sql"""UPDATE events SET geom = ST_SetSRID(ST_Point(25.4, 36.4), 4326), central = -1610, plus_minus = 14, names = '{Eruption of Santorini}', catalogue = 'gvp' WHERE id = 'gvp_13879'""",
    sql"INSERT INTO event_aliases (alias, event_id) VALUES ('zz_ash', 'gvp_13879')",
    sql"""INSERT INTO findings (id, citekey, claim, geom, period, creator)
          VALUES ('zzf_near', 'zzvolc2004_ash', 'near claim', ST_SetSRID(ST_Point(34.5, 40.1), 4326), int8range(-1310, -1290, '[]'), $creatorJson::jsonb)""",
    sql"""INSERT INTO attestations (citekey, target_type, target_id, quote, note, creator) VALUES
          ('zzvolc2004_ash', 'event', 'zz_battle', 'fought below the walls', NULL, $creatorJson::jsonb),
          ('zzhill1990_battle', 'place', 'zz_hill', NULL, 'the hill', $creatorJson::jsonb)"""
  )
