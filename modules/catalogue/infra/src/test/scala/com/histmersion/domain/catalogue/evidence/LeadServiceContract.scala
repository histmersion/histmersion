package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, EventService}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal

import munit.FunSuite

abstract class LeadServiceContract extends FunSuite:
  protected def withSeeded[A](use: (EventService, LeadService) => A): A

  test("leads pages the seeded events like the event service does"):
    withSeeded { (events, leads) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val km = EventService.Tolerance.Km.lifted(300.0)
      val years = EventService.Tolerance.Years.lifted(100L)
      val fromEvents = events
        .leads(Event.Query(), km, years, EventService.Limit.lifted(10), EventService.Offset.counted(0))
        .getOrElse(fail("event leads"))
      val fromLeads = leads
        .leads(Event.Query(), km, years, EventService.Limit.lifted(10), EventService.Offset.counted(0))
        .getOrElse(fail("lead service"))
      assertEquals(fromLeads, fromEvents)
      assertEquals(Event.Lead.Page.Total.rawOf(fromLeads.total), 2)
      assertEquals(fromLeads.leads.map(_.eventId), Vector(EvidenceSamples.gvp.id, EvidenceSamples.zzWar.id))

      val paged = leads
        .leads(Event.Query(), km, years, EventService.Limit.lifted(1), EventService.Offset.counted(1))
        .getOrElse(fail("paged leads"))
      assertEquals(Event.Lead.Page.Total.rawOf(paged.total), 2)
      assertEquals(paged.leads.map(_.eventId), Vector(EvidenceSamples.zzWar.id))
    }

  test("leads honors the query filter"):
    withSeeded { (_, leads) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val filtered = leads
        .leads(
          Event.Query(filter = Event.Query.Filter(title = Some(Event.Query.Filter.Title.lifted("zzmarch")))),
          EventService.Tolerance.Km.lifted(300.0),
          EventService.Tolerance.Years.lifted(100L),
          EventService.Limit.lifted(10),
          EventService.Offset.counted(0)
        )
        .getOrElse(fail("filtered leads"))
      assertEquals(filtered.leads.map(_.eventId), Vector(EvidenceSamples.zzWar.id))
    }
