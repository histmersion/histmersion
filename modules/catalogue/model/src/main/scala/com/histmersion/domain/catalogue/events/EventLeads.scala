package com.histmersion
package domain.catalogue.events

object EventLeads:
  final case class Facts(
      eventId: Event.Id,
      label: Event.Label,
      kind: Event.Kind,
      timeSpan: Event.TimeSpan,
      tier: Event.Tier,
      vei: Option[Int],
      magnitude: Option[Double],
      findingsNear: Event.Lead.FindingsNear,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      proposed: Event.Lead.Candidates,
      attesting: Event.Lead.Candidates
  ):
    private[events] def eligible: Boolean =
      tier == Event.Tier.Catalogue && Event.Lead.Candidates.rawOf(attesting) == 0

  def size(vei: Option[Int], magnitude: Option[Double]): Option[Event.Geo.Size] =
    vei
      .map(v => Event.Geo.Size.lifted(s"VEI $v"))
      .orElse(
        magnitude
          .map(m => Event.Geo.Size.lifted("M " + BigDecimal(m).setScale(1, BigDecimal.RoundingMode.HALF_UP).toString))
      )

  def years(timeSpan: Event.TimeSpan): Event.Lead.Years =
    Event.Lead.Years.lifted(
      timeSpan.outer.fold("undated")((a, b) =>
        val x = EventPrecision.yearText(a)
        val y = EventPrecision.yearText(b)
        if a == b then x else s"$x–$y"
      )
    )

  private def quoted(text: String): String = "\"" + text.replace("\"", "'") + "\""

  def actions(
      eventId: Event.Id,
      label: Event.Label,
      yrs: Event.Lead.Years,
      proposed: Event.Lead.Candidates
  ): Vector[Event.Lead.Action] = {
    val base = Vector(
      Event.Lead.Action(
        kind = Event.Lead.Action.Kind.lifted("discover"),
        label = Event.Lead.Action.Label.lifted("search the literature"),
        command = Event.Lead.Action.Command.lifted(
          s"histmersion discover search ${quoted(Event.Label.rawOf(label))} --not-in-db"
        ),
        query = Some(Event.Lead.Action.Query.lifted(Event.Label.rawOf(label)))
      ),
      Event.Lead.Action(
        kind = Event.Lead.Action.Kind.lifted("acquire"),
        label = Event.Lead.Action.Label.lifted("add to the acquire queue"),
        command = Event.Lead.Action.Command.lifted(
          s"histmersion queue acquire add ${quoted(s"literature on ${Event.Label.rawOf(label)} (${Event.Lead.Years.rawOf(yrs)})")} --topic events"
        ),
        query = None
      ),
      Event.Lead.Action(
        kind = Event.Lead.Action.Kind.lifted("goal"),
        label = Event.Lead.Action.Label.lifted("link to a goal"),
        command = Event.Lead.Action.Command.lifted(
          s"histmersion goals link <goal> --query ${quoted(Event.Label.rawOf(label))}"
        ),
        query = Some(Event.Lead.Action.Query.lifted(Event.Label.rawOf(label)))
      )
    )
    base ++ Option
      .when(Event.Lead.Candidates.rawOf(proposed) > 0)(
        Event.Lead.Action(
          kind = Event.Lead.Action.Kind.lifted("confirm"),
          label = Event.Lead.Action.Label.lifted("review the proposed sources"),
          command = Event.Lead.Action.Command.lifted(s"histmersion events links ${Event.Id.rawOf(eventId)}"),
          query = None
        )
      )
      .toVector
  }

  def of(facts: Facts): Option[Event.Lead] =
    if !facts.eligible then None
    else
      val kindLabel = EventTaxonomy.Label.rawOf(EventTaxonomy.label(facts.kind))
      val yrs = years(facts.timeSpan)
      val sized = size(facts.vei, facts.magnitude).fold(kindLabel)(s => s"${Event.Geo.Size.rawOf(s)} $kindLabel")
      val around =
        s"${count(Event.Lead.FindingsNear.rawOf(facts.findingsNear).toLong, "finding")} in the corpus within " +
          s"${EventService.Tolerance.Km.rawOf(facts.km).round} km and ±${EventService.Tolerance.Years.rawOf(facts.years)} years"
      val text =
        if Event.Lead.Candidates.rawOf(facts.proposed) > 0 then
          s"No source in the corpus is confirmed to discuss this $sized (${Event.Lead.Years.rawOf(yrs)}) — " +
            s"${count(Event.Lead.Candidates.rawOf(facts.proposed).toLong, "source")} possibly discuss it (unconfirmed); $around"
        else s"No source in the corpus discusses this $sized (${Event.Lead.Years.rawOf(yrs)}) — $around"
      Some(
        Event.Lead(
          eventId = facts.eventId,
          label = facts.label,
          kind = EventTaxonomy.canonical(facts.kind),
          tier = facts.tier,
          years = yrs,
          text = Event.Lead.Text.lifted(text),
          actions = actions(facts.eventId, facts.label, yrs, facts.proposed),
          findingsNear = facts.findingsNear,
          candidates = facts.proposed
        )
      )

  private def count(n: Long, singular: String): String =
    if n == 1 then s"$n $singular" else s"$n ${singular}s"
