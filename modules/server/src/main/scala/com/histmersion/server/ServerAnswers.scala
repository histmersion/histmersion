package com.histmersion.server

import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.domain.catalogue.periods.HistoricalPeriod
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.personal.{Bookmark, Note, Personal, Target}
import com.histmersion.operations.grant.Grant
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.registry.{Answers, Undecodable}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import com.histmersion.util.runtime.Graph
import com.histmersion.util.settings.{Access, Restarter, Setting, Write}

final class ServerAnswers extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case Grant.Problem.NotPermitted(_, _) =>
      ServerAnswers.entry(
        WireProblem.Group("grant"),
        WireProblem.Case("NotPermitted"),
        WireProblem.Text("the request is not permitted to do this")
      )
    case Undecodable(input, failure) => ServerAnswers.undecodable(input, failure)
    case access: Access.Problem      => ServerAnswers.access(access)
    case setting: Setting.Problem    => ServerAnswers.setting(setting)
    case write: Write.Problem        => ServerAnswers.write(write)
    case Restarter.Problem.NoService =>
      ServerAnswers.entry(
        WireProblem.Group("settings"),
        WireProblem.Case("NoService"),
        WireProblem.Text("this server runs under no service that would start it again; restart it by hand")
      )
    case Graph.Problem.Closed =>
      ServerAnswers.entry(
        WireProblem.Group("server"),
        WireProblem.Case("Closed"),
        WireProblem.Text("the server is stopping and takes no new settings")
      )
    case owner: Personal.Problem           => ServerAnswers.owner(owner)
    case target: Target.Problem            => ServerAnswers.target(target)
    case missing: Bookmark.Problem         => ServerAnswers.bookmark(missing)
    case note: Note.Problem                => ServerAnswers.note(note)
    case period: Period.Problem            => ServerAnswers.period(period)
    case problem: HistoricalPeriod.Problem => ServerAnswers.cataloguePeriod(problem)
    case place: Place.Problem              => ServerAnswers.cataloguePlace(place)
    case _                                 =>
      ServerAnswers.entry(
        WireProblem.Group("server"),
        WireProblem.Case("Unclassified"),
        WireProblem.Text("the server met a problem it has no words for")
      )

object ServerAnswers:
  private def text(raw: String): WireProblem.Text =
    summon[Codec[String, WireProblem.Text, CodecFormat.TextPlain]].decode(raw) match
      case DecodeResult.Value(found) => found
      case _                         => WireProblem.Text("unreadable")

  private def entry(group: WireProblem.Group, problemCase: WireProblem.Case, text: WireProblem.Text): WireProblem =
    WireProblem(group, problemCase, text)

  private def undecodable(input: Undecodable.Input, failure: Undecodable.Failure): WireProblem =
    val problemCase = failure match
      case Undecodable.Failure.Missing         => WireProblem.Case("Missing")
      case Undecodable.Failure.Repeated(_)     => WireProblem.Case("Repeated")
      case Undecodable.Failure.Unknown(_, _)   => WireProblem.Case("Unknown")
      case Undecodable.Failure.Unreadable(_)   => WireProblem.Case("Unreadable")
      case Undecodable.Failure.Unparsable(_)   => WireProblem.Case("Unparsable")
      case Undecodable.Failure.Below(_, _)     => WireProblem.Case("OutOfRange")
      case Undecodable.Failure.Above(_, _)     => WireProblem.Case("OutOfRange")
      case Undecodable.Failure.Malformed(_, _) => WireProblem.Case("Malformed")
    entry(WireProblem.Group("request"), problemCase, Sentence.undecodable(input, failure))

  private def access(problem: Access.Problem): WireProblem =
    val group = WireProblem.Group("access")
    problem match
      case Access.Problem.RefusedNetwork =>
        entry(group, WireProblem.Case("RefusedNetwork"), WireProblem.Text("requests from this network are refused"))
      case Access.Problem.UndeclaredProxy =>
        entry(
          group,
          WireProblem.Case("UndeclaredProxy"),
          WireProblem.Text("the request came through a proxy from a network no proxy-networks setting declares")
        )
      case Access.Problem.UnknownHost =>
        entry(group, WireProblem.Case("UnknownHost"), WireProblem.Text("the Host header names no host of this server"))
      case Access.Problem.ForeignOrigin =>
        entry(
          group,
          WireProblem.Case("ForeignOrigin"),
          WireProblem.Text("a change from another site's page is refused")
        )
      case Access.Problem.KeyRequired =>
        entry(group, WireProblem.Case("KeyRequired"), WireProblem.Text("requests from this network need the API key"))
      case Access.Problem.WrongKey =>
        entry(group, WireProblem.Case("WrongKey"), WireProblem.Text("the API key is not this server's"))
      case Access.Problem.StaleSession =>
        entry(
          group,
          WireProblem.Case("StaleSession"),
          WireProblem.Text("the page's session is from before the server restarted: reload the page")
        )
      case Access.Problem.ForgedRequest =>
        entry(
          group,
          WireProblem.Case("ForgedRequest"),
          WireProblem.Text("a change carrying the page's session must carry its token too")
        )

  private def write(problem: Write.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Write.Problem.NothingToChange =>
        entry(group, WireProblem.Case("NothingToChange"), WireProblem.Text("the request names no setting to change"))
      case Write.Problem.Unknown(_) =>
        entry(group, WireProblem.Case("Unknown"), WireProblem.Text("no setting has this key"))
      case Write.Problem.WrongKind(_, _) =>
        entry(group, WireProblem.Case("WrongKind"), WireProblem.Text("the value is not of its setting's kind"))
      case Write.Problem.OnlyFromEnvironment(_, _) =>
        entry(
          group,
          WireProblem.Case("OnlyFromEnvironment"),
          WireProblem.Text("this credential is read from its environment variable, never from the file")
        )
      case Write.Problem.NotAReference(_) =>
        entry(
          group,
          WireProblem.Case("NotAReference"),
          WireProblem.Text("a credential in the file is a reference: env:NAME, <vault>:<name> or value:<key>")
        )
      case Write.Problem.LiteralWithheld(_) =>
        entry(
          group,
          WireProblem.Case("LiteralWithheld"),
          WireProblem.Text("writing the key itself into the file needs the literal consent")
        )
      case Write.Problem.Changed(_, _) =>
        entry(
          group,
          WireProblem.Case("Changed"),
          WireProblem.Text("the settings file changed since it was read; read it again")
        )
      case Write.Problem.Substituted(_) =>
        entry(
          group,
          WireProblem.Case("Substituted"),
          WireProblem.Text("the setting is written with a substitution or an include; change it in the file by hand")
        )
      case Write.Problem.Included(_, _) =>
        entry(
          group,
          WireProblem.Case("Included"),
          WireProblem.Text("the setting is written in a file the settings file includes; change it there by hand")
        )
      case Write.Problem.NotReadBack(_) =>
        entry(
          group,
          WireProblem.Case("NotReadBack"),
          WireProblem.Text("the edited file does not read back as the change asked")
        )

  private def owner(problem: Personal.Problem): WireProblem = problem match
    case Personal.Problem.Anonymous =>
      entry(
        WireProblem.Group("personal"),
        WireProblem.Case("Anonymous"),
        WireProblem.Text("bookmarks, notes and read marks are a person's: an anonymous request has none")
      )

  private def target(problem: Target.Problem): WireProblem =
    val group = WireProblem.Group("target")
    problem match
      case Target.Problem.MissingKey =>
        entry(group, WireProblem.Case("MissingKey"), WireProblem.Text("an item is marked by its key: id is missing"))
      case Target.Problem.MissingPoint =>
        entry(
          group,
          WireProblem.Case("MissingPoint"),
          WireProblem.Text("a place on the map needs both lat and lon")
        )
      case Target.Problem.MissingPeriod =>
        entry(group, WireProblem.Case("MissingPeriod"), WireProblem.Text("a period needs both from and to"))
      case Target.Problem.EmptyView =>
        entry(
          group,
          WireProblem.Case("EmptyView"),
          WireProblem.Text("a map view needs its state, a place or a period")
        )
      case Target.Problem.OutOfRange(_) =>
        entry(group, WireProblem.Case("OutOfRange"), WireProblem.Text("a value of the target is out of its range"))

  private def bookmark(problem: Bookmark.Problem): WireProblem = problem match
    case Bookmark.Problem.Missing(_) =>
      entry(WireProblem.Group("bookmark"), WireProblem.Case("Missing"), WireProblem.Text("no bookmark has this id"))

  private def note(problem: Note.Problem): WireProblem =
    val group = WireProblem.Group("note")
    problem match
      case Note.Problem.Missing(_) =>
        entry(group, WireProblem.Case("Missing"), WireProblem.Text("no note has this id"))
      case Note.Problem.Changed(_, _) =>
        entry(
          group,
          WireProblem.Case("Changed"),
          WireProblem.Text("the note changed since it was read; read it again")
        )
      case Note.Problem.Unattached(_) =>
        entry(
          group,
          WireProblem.Case("Unattached"),
          WireProblem.Text("a note is written on an item or a place on the map, never on a view or a period")
        )

  private def period(problem: Period.Problem): WireProblem = problem match
    case Period.Problem.EndsBeforeStart(_, _) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("EndsBeforeStart"),
        WireProblem.Text("the period ends before it starts")
      )

  private def cataloguePlace(problem: Place.Problem): WireProblem = problem match
    case Place.Problem.Missing(id) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no place has this id `${id.shown}`")
      )
    case Place.Problem.UnknownPick(raw, known) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("UnknownPick"),
        ServerAnswers.text(s"${raw.shown}: unknown geo pick (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case Place.Problem.NotAYear(bound, reason) =>
      entry(
        WireProblem.Group("place"),
        WireProblem.Case("NotAYear"),
        ServerAnswers.text(s"the ${bound.shown} bound is no historical year: ${reason.shown}")
      )

  private def cataloguePeriod(problem: HistoricalPeriod.Problem): WireProblem = problem match
    case HistoricalPeriod.Problem.Missing(id) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Missing"),
        ServerAnswers.text(s"no period has this id `${id.shown}`")
      )
    case HistoricalPeriod.Problem.Orphaned(id, parent) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("Orphaned"),
        ServerAnswers.text(s"period `${id.shown}` names `${parent.shown}` as its parent, but no such period is stored")
      )
    case HistoricalPeriod.Problem.UnknownSource =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("UnknownSource"),
        WireProblem.Text("the period source is unknown (available: periodo)")
      )
    case HistoricalPeriod.Problem.UnreadableJson(detail) =>
      entry(WireProblem.Group("period"), WireProblem.Case("UnreadableJson"), ServerAnswers.text(detail.shown))
    case HistoricalPeriod.Problem.UnknownPreset(region) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("UnknownPreset"),
        ServerAnswers.text(s"unknown timeline preset `${region.shown}`")
      )
    case HistoricalPeriod.Problem.NotAYear(bound, reason) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("NotAYear"),
        ServerAnswers.text(s"the ${bound.shown} search bound is no historical year: ${reason.shown}")
      )
    case HistoricalPeriod.Problem.NoCollection(collections, detail) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("NoCollection"),
        ServerAnswers.text(
          s"no PeriodO collection ${collections.map(_.shown).mkString(", ")} in the dump: ${detail.shown}"
        )
      )

  private def setting(problem: Setting.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Setting.Problem.Unreadable(_) =>
        entry(group, WireProblem.Case("Unreadable"), WireProblem.Text("the settings file cannot be read"))
      case Setting.Problem.Mistyped(_, _) =>
        entry(
          group,
          WireProblem.Case("Mistyped"),
          WireProblem.Text("an environment variable is not of its setting's kind")
        )
      case Setting.Problem.Malformed(_) =>
        entry(group, WireProblem.Case("Malformed"), WireProblem.Text("a setting's value does not parse"))
