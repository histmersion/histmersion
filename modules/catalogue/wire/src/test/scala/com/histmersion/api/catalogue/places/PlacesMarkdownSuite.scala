package com.histmersion.api.catalogue.places

import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class PlacesMarkdownSuite extends FunSuite:
  private val land: Place.Summary = Place.Summary(
    id = Place.Id("zz_land"),
    label = Place.Label("Zzland"),
    kind = Place.Kind("region"),
    periodStart = Some(Year(-2000L)),
    periodEnd = Some(Year(-1000L)),
    source = None,
    names = Place.Names("Zzland, Zzlandia"),
    contested = Place.Contested(literal = false),
    dating = Place.Dating.Stated,
    importSource = None
  )

  private val march: Place.Summary = Place.Summary(
    id = Place.Id("zz_march"),
    label = Place.Label("Zzmarch"),
    kind = Place.Kind("region"),
    periodStart = Some(Year(-1600L)),
    periodEnd = Some(Year(-1200L)),
    source = None,
    names = Place.Names("Zzmarch"),
    contested = Place.Contested(literal = false),
    dating = Place.Dating.Stated,
    importSource = None
  )

  private val hill: Place.Summary = Place.Summary(
    id = Place.Id("zz_hill"),
    label = Place.Label("Zzhill"),
    kind = Place.Kind("site"),
    periodStart = Some(Year(-1650L)),
    periodEnd = Some(Year(-1180L)),
    source = None,
    names = Place.Names("Zzhill, Zzhill Höyük, Zzhügel"),
    contested = Place.Contested(literal = false),
    dating = Place.Dating.Stated,
    importSource = None
  )

  private def hillHit: Place.Hit =
    Place.Hit(
      id = hill.id,
      label = hill.label,
      kind = hill.kind,
      periodStart = hill.periodStart,
      periodEnd = hill.periodEnd,
      source = hill.source,
      names = hill.names,
      matchedName = Some(Place.MatchedName("Zzhill")),
      findings = Place.Findings(1),
      contested = Place.Contested(literal = false),
      dating = Place.Dating.Stated,
      importSource = None
    )

  private def hillDetail: Place.Detail =
    Place.Detail(
      place = hill,
      geometry = Some(Place.Geometry("""{"type":"Point","coordinates":[34.6,40]}""")),
      parents = Vector(land, march),
      children = Vector.empty,
      findings = Place.Findings(1),
      asOf = None,
      contested = Place.Contested(literal = false),
      footprints = Vector(
        Place.Footprint(
          id = Place.FootprintId(4),
          placeId = hill.id,
          role = Place.Role("extent"),
          period = Place.Period(start = Some(Year(-1650L)), end = Some(Year(-1180L))),
          certainty = Some(Place.Certainty("approximate")),
          accuracyM = None,
          citekey = None
        )
      ),
      links = Vector.empty,
      types = Vector.empty,
      counts = None,
      hasBoundary = Place.HasBoundary(literal = false),
      descriptions = Vector.empty,
      timeBasis = Place.TimeBasis.Dated,
      locationPrecision = Place.LocationPrecision.Stated,
      media = Vector.empty,
      siteType = None,
      record = Place.Record.empty,
      creator = Some(
        Place.Creator(
          kind = Place.CreatorKind("unattributed"),
          surface = Some(Place.CreatorSurface("rest")),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      ),
      createdAt = Some(Place.CreatedAt("TS"))
    )

  test("an empty search renders the no-matching line"):
    assertEquals(Place.markdownHits(Vector.empty, None).shown, "_No matching places._")

  test("a search renders the hits with the as-of note, as the oracle tool does"):
    val rendered = Place.markdownHits(Vector(hillHit), Some(Year(-1300L))).shown
    val expected =
      "### 1 place(s) · as of 1300 BCE\n\n" +
        "- **Zzhill** — `zz_hill`  \n  _site · 1650 BCE–1180 BCE · 1 finding(s)_"
    assertEquals(rendered, expected)

  test("a place renders the card with footprints, parents and hierarchy, as the oracle tool does"):
    val rendered = Place.markdownDetail(hillDetail).shown
    val expected =
      "# Zzhill\n\n" +
        "_`zz_hill` · site · 1650 BCE–1180 BCE · 1 finding(s)_  \n" +
        "**Also known as:** Zzhill, Zzhill Höyük, Zzhügel  \n" +
        "_Created by an unnamed caller via the REST API at TS_  \n" +
        "**Geometry:** {\"type\":\"Point\"… (GeoJSON)\n\n" +
        "**Footprints (1)**\n" +
        "- extent · 1650 BCE–1180 BCE · _approximate_\n\n" +
        "**Part of**\n" +
        "- Zzland `zz_land` _(region)_\n" +
        "- Zzmarch `zz_march` _(region)_\n\n" +
        "## Hierarchy\n\n" +
        "- **Zzhill** `zz_hill` _(site, 1 finding(s))_"
    assertEquals(rendered, expected)

  test("a sourced place renders the source line and the footprint citekey"):
    val camp = Place.Summary(
      id = Place.Id("zz_camp_north"),
      label = Place.Label("Zzcamp"),
      kind = Place.Kind("site"),
      periodStart = Some(Year(-1350L)),
      periodEnd = Some(Year(-1250L)),
      source = Some(Place.Source("a survey map")),
      names = Place.Names("Zzcamp, Zzlager"),
      contested = Place.Contested(literal = false),
      dating = Place.Dating.Stated,
      importSource = None
    )
    val detail = Place.Detail(
      place = camp,
      geometry = hillDetail.geometry,
      parents = Vector(land),
      children = Vector.empty,
      findings = Place.Findings(0),
      asOf = None,
      contested = Place.Contested(literal = false),
      footprints = Vector(
        Place.Footprint(
          id = Place.FootprintId(7),
          placeId = camp.id,
          role = Place.Role("extent"),
          period = Place.Period(start = Some(Year(-1350L)), end = Some(Year(-1250L))),
          certainty = Some(Place.Certainty("approximate")),
          accuracyM = None,
          citekey = Some(Place.Citekey("a survey map"))
        )
      ),
      links = Vector.empty,
      types = Vector.empty,
      counts = None,
      hasBoundary = Place.HasBoundary(literal = false),
      descriptions = Vector.empty,
      timeBasis = Place.TimeBasis.Dated,
      locationPrecision = Place.LocationPrecision.Stated,
      media = Vector.empty,
      siteType = None,
      record = Place.Record.empty,
      creator = hillDetail.creator,
      createdAt = hillDetail.createdAt
    )
    val rendered = Place.markdownDetail(detail).shown
    val expected =
      "# Zzcamp\n\n" +
        "_`zz_camp_north` · site · 1350 BCE–1250 BCE · 0 finding(s)_  \n" +
        "**Source:** a survey map  \n" +
        "**Also known as:** Zzcamp, Zzlager  \n" +
        "_Created by an unnamed caller via the REST API at TS_  \n" +
        "**Geometry:** {\"type\":\"Point\"… (GeoJSON)\n\n" +
        "**Footprints (1)**\n" +
        "- extent · 1350 BCE–1250 BCE · _approximate_ [[a survey map]]\n\n" +
        "**Part of**\n" +
        "- Zzland `zz_land` _(region)_\n\n" +
        "## Hierarchy\n\n" +
        "- **Zzcamp** `zz_camp_north` _(site)_"
    assertEquals(rendered, expected)

  test("the manual names render as the oracle tool does"):
    val rows = Vector(
      Place.ManualName(
        placeId = hill.id,
        label = hill.label,
        name = Place.Name("Zzhill Höyük"),
        lang = Place.Lang("tr")
      )
    )
    val rendered = Place.markdownNames(rows).shown
    assertEquals(rendered, "1 name(s) added by hand:\n\n- **Zzhill Höyük** (tr) → Zzhill `zz_hill`")
    assertEquals(Place.markdownNames(Vector.empty).shown, "_No names added by hand._")
