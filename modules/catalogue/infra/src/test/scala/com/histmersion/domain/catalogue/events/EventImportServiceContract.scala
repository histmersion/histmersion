package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.{EventLinkService, EvidenceSamples}
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

abstract class EventImportServiceContract extends FunSuite:
  protected def part(name: String, records: Vector[Event.CatalogueRecord]): EventImportService.CataloguePart =
    EventImportService.CataloguePart(EventImportService.CataloguePart.Name.lifted(name), records)

  final protected class ScriptedReader:
    private val current: AtomicReference[List[EventImportService.CataloguePart]] =
      new AtomicReference(List.empty[EventImportService.CataloguePart])

    def set(parts: EventImportService.CataloguePart*): Unit =
      current.set(parts.toList)

    def reader: EventImportService.CatalogueReader = _ => Right(current.get().toVector)

  protected trait PartsProbe:
    def partsOf(provider: String): Map[String, Int]

  final protected class Env(
      val imports: EventImportService,
      val events: EventService,
      val links: EventLinkService,
      val reader: ScriptedReader,
      val parts: PartsProbe
  )

  protected def withServices[A](use: Env => A): A
  protected def withFindings[A](use: Env => A): A

  protected val catalogues: Vector[Event.CatalogueInfo] = Vector(
    Event.CatalogueInfo(
      id = Event.CatalogueInfo.Id("gvp"),
      title = Event.CatalogueInfo.Title("Smithsonian Global Volcanism Program"),
      licence = Event.CatalogueInfo.Licence("terms of use"),
      citation = Event.CatalogueInfo.Citation("GVP citation"),
      home = Event.CatalogueInfo.Home("gvp-home")
    )
  )

  protected val gvpProvider: Event.CatalogueInfo.Id = Event.CatalogueInfo.Id("gvp")
  protected val gvpId: Event.Id = Event.Id("gvp_13879")
  protected val partA: String = "years:-2000..-1001 @ all"
  protected val partB: String = "years:-1000..-1000 @ all"

  protected def record(
      providerId: String,
      label: String,
      notBefore: Year,
      notAfter: Year,
      central: Option[Long] = None,
      plusMinus: Option[Long] = None,
      datingMethod: Option[String] = None,
      description: Option[String] = None,
      group: Option[String] = None,
      names: Vector[Event.Names] = Vector.empty
  ): Event.CatalogueRecord =
    def jsonOpt(raw: Option[String]): String = raw.map(v => "\"" + v + "\"").getOrElse("null")
    val raw =
      s"""{"provider":"gvp","providerId":"$providerId","label":"$label","kind":"eruption",""" +
        s""""timeSpan":{"notBefore":${notBefore.rawValue},"beginBy":null,"endFrom":null,"notAfter":${notAfter.rawValue}},""" +
        s""""central":${central.map(_.toString).getOrElse("null")},""" +
        s""""plusMinus":${plusMinus.map(_.toString).getOrElse("null")},""" +
        s""""datingMethod":${jsonOpt(datingMethod)},""" +
        s""""historicity":"attested","description":${jsonOpt(description)}}"""
    Event.CatalogueRecord(
      provider = Event.CatalogueRecord.Provider.lifted("gvp"),
      providerId = Event.CatalogueRecord.ProviderId.lifted(providerId),
      url = Some(Event.CatalogueRecord.Url.lifted("gvp-url")),
      label = Event.Label.lifted(label),
      kind = Event.Kind.lifted("eruption"),
      timeSpan = Event.TimeSpan(notBefore = Some(notBefore), notAfter = Some(notAfter)),
      central = central.map(Event.Central.lifted(_)),
      plusMinus = plusMinus.map(Event.PlusMinus.lifted(_)),
      datingMethod = datingMethod.map(Event.DatingMethod.lifted(_)),
      lat = Some(Place.Lat(36.4)),
      lon = Some(Place.Lon(25.4)),
      vei = Some(Event.CatalogueRecord.Vei.lifted(7)),
      magnitude = None,
      deaths = None,
      historicity = Event.Historicity.lifted("attested"),
      description = description.map(Event.Description.lifted(_)),
      names = names,
      wikidata = None,
      group = group.map(Event.CatalogueRecord.Group.lifted(_)),
      raw = Event.CatalogueRecord.Raw.lifted(raw)
    )

  protected def santorini(
      label: String = "Eruption of Santorini",
      description: Option[String] = Some("Confirmed Eruption at Santorini; VEI 7")
  ): Event.CatalogueRecord =
    record(
      providerId = "13879",
      label = label,
      notBefore = Year(-1624L),
      notAfter = Year(-1596L),
      central = Some(-1610L),
      plusMinus = Some(14L),
      datingMethod = Some("Isotopic: 14C (calibrated)"),
      description = description,
      group = Some("volcano:212040"),
      names = Vector(Event.Names.lifted("Santorini eruption"))
    )

  protected def importRequest(
      from: Option[Year] = None,
      to: Option[Year] = None,
      dryRun: Boolean = false,
      refresh: Boolean = false
  ): EventImportService.Request =
    EventImportService.Request(
      provider = gvpProvider,
      dryRun = EventImportService.DryRun.lifted(dryRun),
      from = from,
      to = to,
      limit = None,
      bbox = None,
      minVei = None,
      minMagnitude = None,
      refresh = EventImportService.DryRun.lifted(refresh)
    )

  protected def patchOf(
      label: Option[Event.Label] = None,
      description: Option[Event.Description] = None,
      citekey: Option[Event.Citekey] = None,
      timeSpan: Option[Event.TimeSpan] = None
  ): Event.Patch =
    Event.Patch(
      label = label,
      kind = None,
      timeSpan = timeSpan,
      historicity = None,
      geometry = None,
      placeId = None,
      parentId = None,
      description = description,
      citekey = citekey,
      scale = None,
      wikidata = None,
      datings = None,
      edges = None,
      participants = None
    )

  protected def gvpSpan: Event.TimeSpan =
    Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L)))

  test("import reads the parts, creates the event, marks the parts and reports the counts"):
    withServices { env =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      env.reader.set(
        part(
          partA,
          Vector(
            santorini(),
            record(providerId = "13880", label = "Later eruption", notBefore = Year(-197L), notAfter = Year(-196L)),
            record(providerId = "13882", label = "Recent eruption", notBefore = Year(46L), notAfter = Year(93L))
          )
        ),
        part(partB, Vector.empty)
      )
      val progress = Vector.newBuilder[EventImportService.Progress]
      val report =
        env.imports
          .importCatalogue(
            importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L))),
            p => progress += p
          )
          .getOrElse(fail("import"))
      assertEquals(EventImportService.Count.rawOf(report.records), 3)
      assertEquals(EventImportService.Count.rawOf(report.kept), 1)
      assertEquals(EventImportService.Count.rawOf(report.created), 1)
      assertEquals(EventImportService.Count.rawOf(report.matched), 0)
      assertEquals(EventImportService.Count.rawOf(report.merged), 0)
      assertEquals(EventImportService.Count.rawOf(report.updated), 0)
      assertEquals(EventImportService.Count.rawOf(report.parts), 2)
      assertEquals(EventImportService.Count.rawOf(report.requests), 2)
      assertEquals(
        report.skipped.map(s =>
          (
            EventImportService.Report.Skipped.Key.rawOf(s.key),
            EventImportService.Report.Skipped.N.rawOf(s.n)
          )
        ),
        Vector(("after -1000", 2))
      )
      assertEquals(
        report.byKind.map(b =>
          (EventImportService.Report.ByKind.Key.rawOf(b.key), EventImportService.Report.ByKind.N.rawOf(b.n))
        ),
        Vector(("eruption", 1))
      )
      assertEquals(report.matchedEvents, Vector.empty)
      assertEquals(EventImportService.Count.rawOf(report.corrections.kept), 0)
      assertEquals(EventImportService.Count.rawOf(report.corrections.retired), 0)
      assertEquals(EventImportService.Count.rawOf(report.corrections.conflicts), 0)
      assertEquals(EventImportService.DryRun.rawOf(report.dryRun), false)
      assertEquals(Event.CatalogueInfo.Licence.rawOf(report.licence), "terms of use")
      assertEquals(Event.CatalogueInfo.Citation.rawOf(report.citation), "GVP citation")
      val entry = env.events.get(gvpId).toOption.flatten.getOrElse(fail("created event"))
      assertEquals(entry.event.label, Event.Label("Eruption of Santorini"))
      assertEquals(entry.event.timeSpan, gvpSpan)
      assertEquals(entry.event.central, Some(Event.Central(-1610L)))
      assertEquals(entry.event.plusMinus, Some(Event.PlusMinus(14L)))
      assertEquals(entry.event.datingMethod, Some(Event.DatingMethod("Isotopic: 14C (calibrated)")))
      assertEquals(entry.event.catalogue, Some(Event.Catalogue("gvp")))
      assertEquals(entry.event.names.map(Event.Names.rawOf), Vector("Santorini eruption"))
      assertEquals(env.parts.partsOf("gvp"), Map(partA -> 3, partB -> 0))
      assertEquals(
        EventImportService.Progress.rawOf(progress.result().last),
        "gvp: 3 record(s) read, 1 kept · created 1 event(s), 0 merged with another record of the same thing, " +
          "0 matched to stored events · kinds: eruption 1 · skipped: after -1000 2"
      )
    }

  test("a dry run reports the import but writes no event and no part"):
    withServices { env =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      env.reader.set(part(partA, Vector(santorini())))
      val report =
        env.imports
          .importCatalogue(
            importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L)), dryRun = true),
            _ => ()
          )
          .getOrElse(fail("dry run"))
      assertEquals(EventImportService.Count.rawOf(report.created), 1)
      assertEquals(EventImportService.Count.rawOf(report.kept), 1)
      assertEquals(EventImportService.DryRun.rawOf(report.dryRun), true)
      assertEquals(env.events.get(gvpId).toOption.flatten.isEmpty, true)
      assertEquals(env.parts.partsOf("gvp"), Map.empty)
    }

  test("re-import matches the stored event, applies its corrections and reconciles them"):
    withServices { env =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      env.reader.set(part(partA, Vector(santorini())))
      val _ = env.imports
        .importCatalogue(importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L))), _ => ())
        .getOrElse(fail("import"))
      val patched = env.events
        .patch(
          gvpId,
          patchOf(
            label = Some(Event.Label("A person's name")),
            description = Some(Event.Description("A different description")),
            citekey = Some(Event.Citekey.lifted("zznew2026"))
          )
        )
        .getOrElse(fail("patch"))
      assertEquals(patched.event.label, Event.Label("A person's name"))
      env.reader.set(
        part(partA, Vector(santorini(label = "A person's name", description = Some("Brand new description"))))
      )
      val report = env.imports
        .importCatalogue(importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L))), _ => ())
        .getOrElse(fail("re-import"))
      assertEquals(EventImportService.Count.rawOf(report.matched), 1)
      assertEquals(report.matchedEvents, Vector(gvpId))
      assertEquals(EventImportService.Count.rawOf(report.created), 0)
      assertEquals(EventImportService.Count.rawOf(report.corrections.kept), 1)
      assertEquals(EventImportService.Count.rawOf(report.corrections.retired), 1)
      assertEquals(EventImportService.Count.rawOf(report.corrections.conflicts), 1)
      val after = env.events.get(gvpId).toOption.flatten.getOrElse(fail("after"))
      assertEquals(after.event.label, Event.Label("A person's name"))
      assertEquals(after.event.description, Some(Event.Description("A different description")))
      val corrections = env.events
        .corrections(
          status = None,
          event = Some(gvpId),
          limit = EventService.Limit(10),
          offset = EventService.Offset(0)
        )
        .toOption
        .get
      assertEquals(
        corrections.corrections
          .map(c => (Event.Correction.Field.rawOf(c.field), c.status))
          .sortBy(_._1),
        Vector(
          ("citekey", Event.Correction.Status.Active),
          ("description", Event.Correction.Status.Conflict)
        )
      )
      val agreed = env.events
        .corrections(
          status = Some(Event.Correction.Status.Agreed),
          event = Some(gvpId),
          limit = EventService.Limit(10),
          offset = EventService.Offset(0)
        )
        .toOption
        .get
      assertEquals(
        agreed.corrections.map(c => (Event.Correction.Field.rawOf(c.field), c.status)),
        Vector(("label", Event.Correction.Status.Agreed))
      )
    }

  test("an import with refresh clears the provider's parts before marking the new ones"):
    withServices { env =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      env.reader.set(part(partA, Vector(santorini())), part(partB, Vector.empty))
      val _ = env.imports
        .importCatalogue(importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L))), _ => ())
        .getOrElse(fail("import"))
      assertEquals(env.parts.partsOf("gvp"), Map(partA -> 1, partB -> 0))
      env.reader.set(part(partA, Vector(santorini())))
      val _ = env.imports
        .importCatalogue(
          importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L)), refresh = true),
          _ => ()
        )
        .getOrElse(fail("refresh import"))
      assertEquals(env.parts.partsOf("gvp"), Map(partA -> 1))
    }

  test("rederive re-applies the stored records with the corrections kept, and a dry run writes nothing"):
    withServices { env =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      env.reader.set(part(partA, Vector(santorini())))
      val _ = env.imports
        .importCatalogue(importRequest(from = Some(Year(-2000L)), to = Some(Year(-1000L))), _ => ())
        .getOrElse(fail("import"))
      val _ = env.events
        .patch(gvpId, patchOf(label = Some(Event.Label("A person's name"))))
        .getOrElse(fail("patch"))
      val dry = env.imports
        .rederive(
          EventImportService
            .RederiveRequest(provider = Some(gvpProvider), dryRun = EventImportService.DryRun.lifted(true)),
          _ => ()
        )
        .getOrElse(fail("dry rederive"))
      assertEquals(EventImportService.Count.rawOf(dry.records), 1)
      assertEquals(EventImportService.Count.rawOf(dry.changed), 1)
      assertEquals(EventImportService.Count.rawOf(dry.updated), 0)
      assertEquals(env.events.get(gvpId).toOption.flatten.get.event.label, Event.Label("A person's name"))
      val report = env.imports
        .rederive(
          EventImportService
            .RederiveRequest(provider = Some(gvpProvider), dryRun = EventImportService.DryRun.lifted(false)),
          _ => ()
        )
        .getOrElse(fail("rederive"))
      assertEquals(EventImportService.Count.rawOf(report.records), 1)
      assertEquals(EventImportService.Count.rawOf(report.changed), 1)
      assertEquals(EventImportService.Count.rawOf(report.updated), 1)
      assertEquals(
        report.examples.map(EventImportService.RederiveReport.Example.rawOf),
        Vector("gvp_13879 re-derived")
      )
      val after = env.events.get(gvpId).toOption.flatten.getOrElse(fail("after"))
      assertEquals(after.event.label, Event.Label("A person's name"))
      assertEquals(after.event.central, Some(Event.Central(-1610L)))
      assertEquals(after.event.timeSpan, gvpSpan)
    }

  test("candidates computes link candidates for the requested event through the source filter port"):
    withFindings { env =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val report = env.imports
        .candidates(
          EventImportService.CandidatesRequest(
            all = EventImportService.All.lifted(false),
            event = Some(EvidenceSamples.zzBattle.id),
            limit = None
          ),
          _ => ()
        )
        .getOrElse(fail("candidates"))
      assertEquals(EventImportService.Count.rawOf(report.events), 1)
      assertEquals(EventImportService.Count.rawOf(report.computed), 1)
      assertEquals(EventImportService.Count.rawOf(report.candidates), 1)
      val stored = env.links
        .candidates(EvidenceSamples.zzBattle.id, EventLinkService.Rejected.Hidden) match
        case Right(rows) => rows
        case Left(_)     => fail("stored candidates")
      assertEquals(stored.map(c => Event.Citekey.rawOf(c.citekey)), Vector("zzvolc2004_ash"))
    }
