package com.histmersion
package web.library

import api.basemap.{Basemap, BasemapOperations}
import api.data.exchange.{Bundle, BundleOperations, Merge, MergeHistory, MergeOperations}
import api.jobs.JobInfo
import api.kernel.operation.Permission
import api.kernel.problem.{Outcome, Problem}
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.Citekey
import api.settings.instance.UiConfig
import kernel.Newtype
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.{BaseStyle, Delay, ExplorePage}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.widgets.Icon
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{document, Blob, EventTarget, File, HTMLAnchorElement, HTMLInputElement, URL}

import java.time.Duration
import java.util.Locale

import scala.math.max
import scala.scalajs.js.Array as JsArray

final class MergeView(
    hash: HashState[UiState],
    held: Entitlements,
    transport: Fetcher,
    settings: UiConfig,
    open: WindowKey => Unit
):
  def element: HtmlElement = held.allowed[Permission.SettingsRead].fold(Sidebar.refused)(reading)

  private def reading(allowed: Allowed[Permission.SettingsRead]): HtmlElement =
    given Allowed[Permission.SettingsRead] = allowed
    val planning = Request.of(MergeOperations, MergeOperations.Plan, transport)
    val session = Request.of(MergeOperations, MergeOperations.Session, transport)
    val parsing = Request.of(MergeOperations, MergeOperations.Resolutions, transport)
    val writing = held.allowed[Permission.SettingsWrite].map(MergeView.Writing(_, allowed, transport))
    val instance = held.allowed[Permission.InstanceRead]
    val status = instance.map(Request.of(BasemapOperations, BasemapOperations.Status, transport)(using _))
    val basemap: Var[Option[Basemap.Status]] = Var(None)
    val digest: Var[Option[Bundle.Digest]] = Var(None)
    val typed: Var[Option[Bundle.Digest]] = Var(None)
    val plan: Var[Option[Merge.Plan]] = Var(None)
    val decisions: Var[Merge.Resolution] = Var(MergeView.empty)
    val expected: Var[Option[Bundle.Time]] = Var(None)
    val selected: Var[Option[Merge.Issue.Id]] = Var(None)
    val filter: Var[String] = Var("")
    val failure: Var[Option[String]] = Var(None)
    val message: Var[Option[String]] = Var(None)
    val job: Var[Option[Merge.Apply]] = Var(None)
    val confirm: Var[Boolean] = Var(false)
    val readFrom: Var[Option[String]] = Var(None)
    val busy: Signal[Boolean] = planning.state.map(MergeView.loading)

    def replan(): Unit = digest.now().foreach { bundle =>
      planning.run(Merge.Plan.Request(bundle, Some(decisions.now()), None, None, None, None))
    }
    def opened(bundle: Bundle.Digest): Unit =
      digest.set(Some(bundle))
      plan.set(None)
      selected.set(None)
      expected.set(None)
      decisions.set(MergeView.empty)
      job.set(None)
      confirm.set(false)
      failure.set(None)
      message.set(None)
      if !hash.now().bundle.contains(bundle) then hash.update(_.merging(Some(bundle)))
      session.run(bundle)
    def kept(next: Merge.Resolution): Unit =
      decisions.set(next)
      writing.fold(replan())(write =>
        digest.now().foreach(bundle => write.save.run((bundle, Merge.Session.Change(expected.now(), next))))
      )
    def decide(issue: Merge.Issue.Id, choice: Option[MergeView.Choice], text: Option[Merge.Text]): Unit =
      message.set(None)
      kept(MergeView.decide(decisions.now(), issue, choice, text))
    def download(shown: Merge.Plan): Unit =
      val blob = Blob(JsArray(LibraryPage.written(shown.template)))
      val address = URL.createObjectURL(blob)
      document.createElement("a") match
        case anchor: HTMLAnchorElement =>
          anchor.href = address
          anchor.setAttribute("download", s"resolutions-${LibraryPage.written(shown.planHash)}.yaml")
          val _ = document.body.appendChild(anchor)
          anchor.click()
          anchor.remove()
        case _ => ()
      URL.revokeObjectURL(address)
    def readResolutions(file: File): Unit =
      readFrom.set(Some(file.name))
      val _ = file
        .text()
        .`then`[Unit](text =>
          MyLibrary.present[Merge.Resolution.Text](text) match
            case Some(found) => parsing.run(found)
            case None        => failure.set(Some(s"${file.name} is empty."))
        )

    def page: HtmlElement = div(
      Classes.of(Class.ToolPane, Class.MergePane),
      session.state --> {
        case Loaded.Ready(saved) =>
          expected.set(saved.updatedAt)
          decisions.set(saved.resolutions)
          replan()
        case Loaded.Failed(error) if error.outcome == Outcome.NotFound => replan()
        case Loaded.Failed(error) => failure.set(Some(s"the review draft: ${MergeView.said(error.problems.toVector)}"))
        case Loaded.Unreachable(_) | Loaded.Garbled => failure.set(Some("the review draft could not be read"))
        case Loaded.Idle | Loaded.Loading(_)        => ()
      },
      planning.state --> {
        case Loaded.Ready(shown) =>
          failure.set(None)
          plan.set(Some(shown))
          if selected.now().forall(id => !shown.issues.exists(_.id == id)) then
            selected.set(MergeView.open(shown).headOption.orElse(shown.issues.headOption).map(_.id))
        case Loaded.Failed(error) => failure.set(Some(s"the plan: ${MergeView.said(error.problems.toVector)}"))
        case Loaded.Unreachable(_) | Loaded.Garbled => failure.set(Some("the plan could not be read"))
        case Loaded.Idle | Loaded.Loading(_)        => ()
      },
      parsing.state --> {
        case Loaded.Ready(read) =>
          message.set(
            Some(
              s"${MergeView.counted(read.resolve.size, "decision")} read from ${readFrom.now().getOrElse("the file")}"
            )
          )
          kept(MergeView.overridden(resolutions = decisions.now(), read = read))
        case Loaded.Failed(error) =>
          failure.set(
            Some(
              s"${readFrom.now().fold("the resolution file")(name => s"the resolution file $name")}: " +
                MergeView.said(error.problems.toVector)
            )
          )
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      writing.fold(emptyNode)(write =>
        div(
          write.save.state --> {
            case Loaded.Ready(saved)  => expected.set(saved.updatedAt); replan()
            case Loaded.Failed(error) =>
              failure.set(Some(s"keeping the decision: ${MergeView.said(error.problems.toVector)}"))
              if error.outcome == Outcome.Conflict then digest.now().foreach(session.run)
            case Loaded.Unreachable(_) | Loaded.Garbled => failure.set(Some("keeping the decision failed"))
            case Loaded.Idle | Loaded.Loading(_)        => ()
          },
          write.upload.state --> {
            case Loaded.Ready(uploaded) =>
              if uploaded.manifest.isEmpty then
                failure.set(Some(s"That file is not a readable bundle: ${MergeView.said(uploaded.problems)}"))
              else opened(uploaded.sha256)
            case Loaded.Failed(error) => failure.set(Some(s"the upload: ${MergeView.said(error.problems.toVector)}"))
            case Loaded.Unreachable(_) | Loaded.Garbled => failure.set(Some("the upload failed"))
            case Loaded.Idle | Loaded.Loading(_)        => ()
          },
          EventStream.merge(write.apply.state.changes, write.follow.state.changes) --> {
            case Loaded.Ready(answer) =>
              job.set(Some(answer))
              if answer.state != Merge.Apply.State.Running then
                if answer.result.exists(result =>
                    result.applied == Bundle.Ok(literal = true) && result.mergeId.isDefined
                  )
                then decisions.set(MergeView.empty)
                if answer.state != Merge.Apply.State.Failed then replan()
            case Loaded.Failed(error) => failure.set(Some(s"the merge: ${MergeView.said(error.problems.toVector)}"))
            case Loaded.Unreachable(_) | Loaded.Garbled => failure.set(Some("the merge could not be followed"))
            case Loaded.Idle | Loaded.Loading(_)        => ()
          },
          Delay.ticking(Delay.configured(settings.jobPollMs)) --> (_ =>
            job.now().filter(_.state == Merge.Apply.State.Running).foreach(active => write.follow.run(active.job))
          )
        )
      ),
      div(
        Classes.of(Class.MergeHead),
        writing.fold(emptyNode)(write =>
          label(
            Classes.of(Class.Btn, Class.MergeUpload),
            Icon.Upload.element,
            " bundle (.hmx)…",
            input(
              typ := "file",
              Classes.of(Class.SrOnly),
              accept := ".hmx",
              onChange --> { event =>
                MergeView.chosen(event.target).foreach(file => write.upload.upload((), file))
              }
            )
          )
        ),
        child.maybe <-- writing.fold(Signal.fromValue(Option.empty[HtmlElement]))(write =>
          write.upload.state.map(state =>
            Option.when(MergeView.loading(state))(span(Classes.of(Class.Muted), " uploading…"))
          )
        ),
        form(
          Classes.of(Class.BtnGroup),
          input(
            Classes.of(Class.Field),
            aria.label := "Bundle digest",
            placeholder := "or a bundle on the server (its digest)",
            controlled(
              value <-- typed.signal.map(_.fold("")(LibraryPage.written(_))),
              onInput.mapToValue --> (raw => typed.set(MyLibrary.present[Bundle.Digest](raw)))
            )
          ),
          button(Classes.of(Class.Btn), typ := "submit", "open", disabled <-- typed.signal.map(_.isEmpty)),
          onSubmit.preventDefault --> (_ => typed.now().foreach(opened))
        ),
        child.maybe <-- plan.signal.map(_.map { shown =>
          span(
            Classes.of(Class.MergeFrom),
            "from ",
            strong(MergeView.who(shown.from)),
            " into ",
            strong(MergeView.who(shown.into)),
            span(
              Classes.of(Class.Muted),
              s" · plan ${LibraryPage.written(shown.planHash)}" +
                shown.asOf.fold("")(at => s" · as of ${LibraryPage.written(at).take(MergeView.dateLength)}")
            )
          )
        }),
        child.maybe <-- plan.signal.map(_.map { shown =>
          div(
            Classes.of(Class.MergeFiles),
            button(
              typ := "button",
              Classes.of(Class.Btn),
              "download decisions",
              title := "the resolution file `merge plan --resolutions` reads",
              onClick --> (_ => download(shown))
            ),
            label(
              Classes.of(Class.Btn),
              "upload decisions…",
              input(
                typ := "file",
                Classes.of(Class.SrOnly),
                accept := ".yaml,.yml",
                onChange --> (event => MergeView.chosen(event.target).foreach(readResolutions))
              )
            ),
            button(
              typ := "button",
              Classes.of(Class.Btn),
              "plan again",
              disabled <-- busy,
              onClick --> (_ => replan())
            )
          )
        })
      ),
      child.maybe <-- failure.signal.map(_.map(said => p(Classes.of(Class.FieldError), role := "alert", said))),
      child.maybe <-- message.signal.map(_.map(said => p(Classes.of(Class.FormOk), said))),
      child <-- plan.signal.combineWith(busy).map {
        case (None, true)  => p(Classes.of(Class.Muted), "Planning…")
        case (None, false) =>
          p(
            Classes.of(Class.Muted),
            "Upload a bundle another collection exported (",
            code("histmersion bundle export"),
            "): its plan lists every question the merge raises, at once."
          )
        case (Some(shown), _) => body(shown)
      },
      status.fold(emptyNode)(request => request.state.map(_.shown) --> basemap.writer),
      onMountCallback { _ =>
        status.foreach(_.run(()))
        hash.now().bundle.foreach(opened)
      }
    )

    def body(shown: Merge.Plan): HtmlElement =
      val (left, total) = MergeView.counter(shown)
      div(
        Classes.of(Class.MergeBody),
        div(
          Classes.of(Class.MergeSummary),
          span(
            Classes.of(Class.MergeCounter),
            Option.when(left == 0)(Classes.of(Class.IsDone)),
            s"$left of $total to decide"
          ),
          span(Classes.of(Class.Muted), MergeView.summary(shown)),
          child.maybe <-- busy.map(active => Option.when(active)(span(Classes.of(Class.Muted), " · planning…")))
        ),
        Option.when(shown.problems.nonEmpty)(
          div(
            Classes.of(Class.MergeProblems),
            role := "alert",
            strong("No decision fixes these: "),
            ul(shown.problems.map(problem => li(LibraryPage.written(problem.text))))
          )
        ),
        Option.when(shown.resolutionErrors.nonEmpty)(
          div(
            Classes.of(Class.MergeProblems),
            role := "alert",
            strong("Decisions that could not be used: "),
            ul(shown.resolutionErrors.map(problem => li(LibraryPage.written(problem.text))))
          )
        ),
        div(
          Classes.of(Class.MergeGrid),
          div(Classes.of(Class.MergeList), issueList(shown)),
          div(
            Classes.of(Class.MergeReview),
            child <-- selected.signal.map(id =>
              shown.issues.find(issue => id.contains(issue.id)) match
                case Some(issue) => review(issue)
                case None        => p(Classes.of(Class.Muted), "Nothing to review: pick an issue on the left.")
            )
          )
        ),
        applySection(shown)
      )

    def issueList(shown: Merge.Plan): HtmlElement =
      val matched = shown.sources
      div(
        input(
          typ := "search",
          Classes.of(Class.Field, Class.MergeFilter),
          placeholder := "filter: id, kind, citekey, slug…",
          aria.label := "filter the issues",
          controlled(value <-- filter.signal, onInput.mapToValue --> filter.writer)
        ),
        children <-- filter.signal.map(text =>
          MergeView.grouped(MergeView.filtered(shown.issues, text)).map { section =>
            val group = section.group
            div(
              h4(Classes.of(Class.MergeGroupTitle), s"${group.title} (${section.issues.size})"),
              ul(
                Classes.of(Class.MergeIssues),
                section.issues.map(issue =>
                  li(
                    Classes.of(Class.MergeIssue, MergeView.groupClass(group)),
                    Classes.when(selected.signal.map(_.contains(issue.id)), Class.IsSelected),
                    button(
                      typ := "button",
                      Classes.of(Class.Btn, Class.BtnBare),
                      code(LibraryPage.written(issue.id)),
                      " ",
                      span(Classes.of(Class.MergeEntity), MergeView.entityWord(issue.entity)),
                      " ",
                      span(issue.left.orElse(issue.right).fold("")(side => LibraryPage.written(side.label))),
                      div(Classes.of(Class.Muted), LibraryPage.written(issue.title)),
                      issue.decision.map(decided =>
                        div(
                          Classes.of(Class.MergeDecided),
                          s"→ ${LibraryPage.written(decided)}" +
                            issue.decidedBy.fold("")(by => s" (${MergeView.decidedWord(by)})")
                        )
                      ),
                      onClick --> (_ => selected.set(Some(issue.id)))
                    )
                  )
                )
              )
            )
          }
        ),
        Option.when(shown.info.nonEmpty)(
          detailsTag(
            Classes.of(Class.MergeInfo),
            summaryTag(s"information (${shown.info.size})"),
            ul(shown.info.map(text => li(LibraryPage.written(text))))
          )
        ),
        Option.when(matched.nonEmpty)(
          detailsTag(
            Classes.of(Class.MergeInfo),
            summaryTag(
              s"sources matched (${matched.count(_.outcome != Merge.Plan.Outcome.New)}) and new " +
                s"(${matched.count(_.outcome == Merge.Plan.Outcome.New)})"
            ),
            ul(
              matched.map(found =>
                li(
                  code(LibraryPage.written(found.rightCitekey)),
                  found.leftCitekey.fold(span(" — new"))(here => span(" → ", sourceLink(here))),
                  span(
                    Classes.of(Class.Muted),
                    s" · ${MergeView.outcomeWord(found.outcome)}" + found.score.fold("")(MergeView.scored)
                  )
                )
              )
            )
          )
        )
      )

    def sourceLink(citekey: Merge.Text): HtmlElement =
      MyLibrary.present[Citekey](LibraryPage.written(citekey)) match
        case Some(key) =>
          a(
            href := ReadingPane.path(key),
            LibraryPage.written(citekey),
            onClick.preventDefault --> (_ => open(WindowKey.Source(key)))
          )
        case None => code(LibraryPage.written(citekey))

    def review(issue: Merge.Issue): HtmlElement =
      val mine = decisions.now().resolve.find(_.issue == issue.id)
      div(
        Classes.of(Class.MergeIssueReview),
        h3(
          code(LibraryPage.written(issue.id)),
          " ",
          MergeView.kindWord(issue.kind),
          span(
            Classes.of(Class.Muted),
            s" · ${MergeView.entityWord(issue.entity)} · ${MergeView.severityWord(issue.severity)}"
          )
        ),
        p(LibraryPage.written(issue.title)),
        issue.condition.map(condition =>
          p(
            Classes.of(Class.Muted),
            s"Applies only if ${LibraryPage.written(condition.issue)} is decided ${LibraryPage.written(MergeView.word(condition.when))}. ",
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnBare),
              s"go to ${LibraryPage.written(condition.issue)}",
              onClick --> (_ => selected.set(Some(condition.issue)))
            )
          )
        ),
        div(
          Classes.of(Class.MergeSides),
          side(MergeView.Who.Here, issue.left, issue.entity),
          side(MergeView.Who.Bundle, issue.right, issue.entity)
        ),
        Option.when(issue.why.nonEmpty)(
          div(Classes.of(Class.MergeWhy), h5("why"), ul(issue.why.map(text => li(LibraryPage.written(text)))))
        ),
        issue.detail.toVector.flatMap(detail =>
          detail.fields.headOption.map(_ => fieldTable(issue, detail.fields)).toVector ++
            detail.text.map(text => articleView(issue, text, mine.flatMap(_.text))).toVector ++
            detail.place.map(placeView).toVector
        ),
        choices(issue)
      )

    def side(who: MergeView.Who, shown: Option[Merge.Issue.Side], entity: Merge.Issue.Entity): HtmlElement =
      div(
        Classes.of(Class.MergeSide, who.mark),
        h5(who.word),
        shown.fold(span(Classes.of(Class.Muted), "nothing")) { found =>
          div(
            if who == MergeView.Who.Here && entity == Merge.Issue.Entity.Source then sourceLink(found.label)
            else code(LibraryPage.written(found.label)),
            found.lines.map(line => div(Classes.of(Class.Muted), LibraryPage.written(line)))
          )
        }
      )

    def fieldTable(issue: Merge.Issue, fields: Vector[Merge.Issue.Field]): HtmlElement =
      table(
        Classes.of(Class.MergeFields),
        thead(tr(th("field"), th("here"), th("result"), th("bundle"))),
        tbody(MergeView.rows(fields).map { (field, differs) =>
          tr(
            Option.when(differs)(Classes.of(Class.IsDiffers)),
            td(LibraryPage.written(field.field)),
            td(field.left.fold("—")(LibraryPage.written(_))),
            MergeView.resultOf(issue, field, issue.decision.flatMap(MergeView.Choice.of)) match
              case Some(Right(text)) => td(Classes.of(Class.MergeResult), text)
              case Some(Left(text))  => td(Classes.of(Class.MergeResult, Class.IsPending), text)
              case None              => td(Classes.of(Class.MergeResult)),
            td(field.right.fold("—")(LibraryPage.written(_)))
          )
        })
      )

    def articleView(issue: Merge.Issue, text: Merge.Issue.Comparison, edited: Option[Merge.Text]): HtmlElement =
      val draft: Var[String] = Var(edited.fold(MergeView.markedText(text))(LibraryPage.written(_)))
      def lines(shown: Vector[Merge.Text]): HtmlElement =
        pre(Classes.of(Class.MergeLines), shown.map(LibraryPage.written(_)).mkString("\n"))
      div(
        Classes.of(Class.MergeDiff),
        h5(
          if text.base.isDefined then "the two versions against their common version"
          else "the two versions (no common version)"
        ),
        text.hunks.map { hunk =>
          if hunk.conflict == Merge.Conflict(literal = false) then
            detailsTag(
              Classes.of(Class.MergeAgreed),
              summaryTag(s"${MergeView.counted(hunk.left.size, "line")} the same on both sides"),
              lines(hunk.left)
            )
          else
            div(
              Classes.of(Class.MergeHunk),
              div(Classes.of(Class.MergeCol, Class.MergeHere), h5("here"), lines(hunk.left)),
              Option.when(hunk.base.nonEmpty || text.base.isDefined)(
                div(Classes.of(Class.MergeCol), h5("common version"), lines(hunk.base))
              ),
              div(Classes.of(Class.MergeCol, Class.MergeBundle), h5("bundle"), lines(hunk.right))
            )
        },
        h5("the merged text"),
        textArea(
          Classes.of(Class.Field, Class.MergeEditor),
          aria.label := "the merged text",
          controlled(value <-- draft.signal, onInput.mapToValue --> draft.writer)
        ),
        div(
          Classes.of(Class.FormActions),
          writing.fold[Modifier[HtmlElement]](MergeView.keyNeeded("decide"))(_ =>
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnPrimary),
              "use this text",
              disabled <-- draft.signal.map(MergeView.hasMarkers),
              title <-- draft.signal.map(shown =>
                if MergeView.hasMarkers(shown) then "resolve every <<<<<<< … >>>>>>> region first"
                else "decide file: with this text"
              ),
              onClick --> (_ =>
                decide(
                  issue.id,
                  Some(MergeView.Choice(Merge.Issue.Alternative.File, Some(MergeView.fileName(issue)))),
                  MyLibrary.present[Merge.Text](draft.now())
                )
              )
            )
          ),
          child.maybe <-- draft.signal.map(shown =>
            Option.when(MergeView.hasMarkers(shown))(
              span(Classes.of(Class.Muted), " conflict markers left in the text")
            )
          )
        )
      )

    def placeView(place: Merge.Issue.Place): HtmlElement =
      val spans = place.leftSpan.toVector ++ place.rightSpan.toVector
      div(
        Classes.of(Class.MergePlace),
        Option.when(place.leftGeometry.isDefined || place.rightGeometry.isDefined)(
          div(
            child.maybe <-- basemap.signal.map(
              _.map(status =>
                MergeMap(
                  BaseStyle(settings, status),
                  hash.now().map,
                  ExplorePage.start(hash.now().map, settings)
                ).element(
                  here = place.leftGeometry.map(LibraryPage.written(_)),
                  bundle = place.rightGeometry.map(LibraryPage.written(_))
                )
              )
            )
          )
        ),
        div(
          Classes.of(Class.MergeLegend),
          span(Classes.of(Class.MergeSwatch, Class.MergeLeft)),
          " here ",
          span(Classes.of(Class.MergeSwatch, Class.MergeRight)),
          " bundle"
        ),
        MergeView.axis(spans).map { (low, high) =>
          div(
            Classes.of(Class.MergeSpans),
            Vector(MergeView.Who.Here -> place.leftSpan, MergeView.Who.Bundle -> place.rightSpan).collect {
              case (who, Some(range)) =>
                val (at, width) = MergeView.bar(range, low, high)
                div(
                  Classes.of(Class.MergeSpanRow),
                  span(Classes.of(Class.MergeSpanLabel), who.word),
                  div(
                    Classes.of(Class.MergeSpanTrack),
                    div(
                      Classes.of(Class.MergeSpanBar, who.side),
                      onMountCallback { mounted =>
                        mounted.thisNode.ref.writeProperty(s"--${Token.MergeAt.name}", MergeView.Share.of(at))
                        mounted.thisNode.ref.writeProperty(s"--${Token.MergeW.name}", MergeView.Share.of(width))
                      }
                    )
                  ),
                  span(Classes.of(Class.Muted), s" ${MergeView.openPeriod(range)}")
                )
            }
          )
        }
      )

    def choices(issue: Merge.Issue): HtmlElement =
      val current = MergeView.chosen(decisions.now(), issue.id)
      val group = s"merge-decision-${LibraryPage.written(issue.id)}"
      val decided = issue.decision.flatMap(MergeView.Choice.of)
      def radio(choice: MergeView.Choice, words: Modifier[HtmlElement]*): HtmlElement =
        label(
          Classes.of(Class.MergeOption),
          input(
            typ := "radio",
            nameAttr := group,
            checked := decided.contains(choice),
            onChange --> (_ => decide(issue.id, Some(choice), None))
          ),
          words,
          " ",
          code(LibraryPage.written(MergeView.Choice.written(choice)))
        )
      def withArgument(alternative: Merge.Issue.Alternative): HtmlElement =
        val argument: Var[Option[String]] = Var(
          current
            .filter(_.alternative == alternative)
            .flatMap(_.argument)
            .orElse(
              issue.suggested.flatMap(MergeView.Choice.of).filter(_.alternative == alternative).flatMap(_.argument)
            )
        )
        def set(): Unit =
          argument
            .now()
            .map(_.trim)
            .filter(_.nonEmpty)
            .foreach(named => decide(issue.id, Some(MergeView.Choice(alternative, Some(named))), None))
        div(
          Classes.of(Class.MergeOption, Class.MergeOptionArg),
          label(
            input(
              typ := "radio",
              nameAttr := group,
              checked := decided.exists(_.alternative == alternative),
              onChange --> (_ => set())
            ),
            MergeView.describe(alternative)
          ),
          input(
            typ := "text",
            Classes.of(Class.Field),
            aria.label := MergeView.describe(alternative),
            placeholder := (if issue.entity == Merge.Issue.Entity.Event then "a new event id" else "a new citekey"),
            controlled(
              value <-- argument.signal.map(_.toList.mkString),
              onInput.mapToValue --> (raw => argument.set(Option(raw).filter(_.nonEmpty)))
            )
          ),
          button(typ := "button", Classes.of(Class.Btn), "set", onClick --> (_ => set()))
        )
      div(
        Classes.of(Class.MergeDecisions),
        h5("decide"),
        writing.fold[Modifier[HtmlElement]](MergeView.keyNeeded("decide"))(_ =>
          div(
            issue.options.map {
              case Merge.Issue.Alternative.Map =>
                div(
                  Vector(issue.left, issue.right).flatten.map(found =>
                    radio(
                      MergeView.Choice(Merge.Issue.Alternative.Map, Some(LibraryPage.written(found.label))),
                      MergeView.describe(Merge.Issue.Alternative.Map),
                      " ",
                      strong(LibraryPage.written(found.label))
                    )
                  )
                )
              case alternative @ (Merge.Issue.Alternative.RenameRight | Merge.Issue.Alternative.RenameLeft) =>
                withArgument(alternative)
              case Merge.Issue.Alternative.File =>
                label(
                  Classes.of(Class.MergeOption),
                  input(
                    typ := "radio",
                    nameAttr := group,
                    checked := decided.exists(_.alternative == Merge.Issue.Alternative.File),
                    disabled := true
                  ),
                  MergeView.describe(Merge.Issue.Alternative.File),
                  span(Classes.of(Class.Muted), " — write it above and press “use this text”")
                )
              case alternative @ (Merge.Issue.Alternative.Both | Merge.Issue.Alternative.KeepLeft |
                  Merge.Issue.Alternative.KeepRight | Merge.Issue.Alternative.Concat | Merge.Issue.Alternative.Hull |
                  Merge.Issue.Alternative.Merge | Merge.Issue.Alternative.KeepUnanchored |
                  Merge.Issue.Alternative.Drop) =>
                radio(MergeView.Choice(alternative, None), MergeView.describe(alternative))
            },
            issue.suggested
              .filter(_ => issue.decision.isEmpty)
              .map(suggested => p(Classes.of(Class.Muted), "suggested: ", code(LibraryPage.written(suggested)))),
            Option.when(current.isDefined)(
              button(
                typ := "button",
                Classes.of(Class.Btn),
                "take the decision back",
                onClick --> (_ => decide(issue.id, None, None))
              )
            )
          )
        )
      )

    def applySection(shown: Merge.Plan): HtmlElement =
      div(
        Classes.of(Class.MergeApply),
        child <-- job.signal.map {
          case Some(active) if active.state == Merge.Apply.State.Running =>
            p(
              Classes.of(Class.Muted),
              s"Applying plan ${LibraryPage.written(active.planHash)}: ${MergeView.seconds(active.elapsedMs)} s so far — the backup is taken first."
            )
          case Some(active)
              if active.state == Merge.Apply.State.Failed || active.state == Merge.Apply.State.Interrupted =>
            div(
              active.problems
                .fold(Vector("the merge failed"))(_.toVector.map(problem => LibraryPage.written(problem.text)))
                .map(said => p(Classes.of(Class.FieldError), role := "alert", said))
            )
          case Some(active) => active.result.fold(div())(appliedReport)
          case None         => div()
        },
        writing.fold[Modifier[HtmlElement]](MergeView.keyNeeded("apply the merge")) { write =>
          child <-- confirm.signal.combineWith(job.signal).map { (asking, active) =>
            val running = active.exists(_.state == Merge.Apply.State.Running)
            if !MergeView.applicable(shown) then
              p(
                Classes.of(Class.Muted),
                if shown.changes == Merge.Count(0) && MergeView.open(shown).isEmpty then
                  "Nothing to apply: the bundle is merged already."
                else "Apply waits until every question is decided and nothing is wrong."
              )
            else if asking then
              div(
                Classes.of(Class.FormActions),
                span(
                  s"Merge ${MergeView.who(shown.from)} into this collection: ${MergeView.changes(shown.changes)}, " +
                    s"plan ${LibraryPage.written(shown.planHash)}. A backup is taken first."
                ),
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnPrimary),
                  "apply now",
                  disabled := running,
                  onClick --> { _ =>
                    confirm.set(false)
                    failure.set(None)
                    digest
                      .now()
                      .foreach(bundle =>
                        write.apply.run(
                          Merge.Apply.Request(bundle, shown.planHash, Some(decisions.now()), None, None, None)
                        )
                      )
                  }
                ),
                button(typ := "button", Classes.of(Class.Btn), "cancel", onClick --> (_ => confirm.set(false)))
              )
            else
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnPrimary),
                s"apply the merge (${MergeView.changes(shown.changes)})",
                disabled := running,
                onClick --> (_ => confirm.set(true))
              )
          }
        }
      )

    def appliedReport(result: MergeHistory.Applied): HtmlElement =
      val tally = result.tally
      def n(count: Merge.Count): String = LibraryPage.written(count)
      if result.applied != Bundle.Ok(literal = true) then
        div(
          Classes.of(Class.FieldError),
          role := "alert",
          p("Not merged: nothing was written."),
          ul(result.problems.map(problem => li(LibraryPage.written(problem.text))))
        )
      else if result.mergeId.isEmpty then p(Classes.of(Class.FormOk), "Nothing to merge: the bundle is merged already.")
      else
        div(
          Classes.of(Class.FormOk, Class.MergeReport),
          p(
            s"Merged as ${result.mergeId.fold("")(id => LibraryPage.written(id).take(MergeView.idLength))}" +
              result.backup.fold("")(file => s" (backup ${LibraryPage.written(file)})") + "."
          ),
          ul(
            li(
              s"${MergeView.counted(MergeView.number(tally.sourcesMerged), "source")} merged (${n(tally.sourcesByScore)} by score), " +
                s"${n(tally.sourcesRenamed)} renamed, ${n(tally.aliases)} old citekeys"
            ),
            li(
              s"${n(tally.findingsMerged)} findings and ${n(tally.assetsMerged)} figures merged; " +
                s"${n(tally.attestationsReanchored)} attestations re-anchored, ${n(tally.attestationsDropped)} dropped"
            ),
            li(
              s"articles: ${n(tally.articlesThreeWay)} three-way, ${n(tally.articlesFastForward)} fast-forward, " +
                s"${n(tally.articlesBoth)} kept twice, ${n(tally.articlesFromFile)} as edited"
            ),
            li(
              s"${n(tally.eventsMerged)} events, ${n(tally.goalsMerged)} goals, ${n(tally.queueMerged)} queue items, " +
                s"${n(tally.placesMerged)} places, ${n(tally.periodsMerged)} periods merged"
            ),
            result.reviews
              .filter(_.nonEmpty)
              .map(reviews => li(s"queued for review: ${reviews.map(LibraryPage.written(_)).mkString(", ")}")),
            result.replanChanges.map(left =>
              li(
                if left == Merge.Count(0) then "planned again: nothing left to do"
                else s"planned again: ${MergeView.changes(left)} left — report it"
              )
            )
          )
        )

    page

object MergeView:
  final class Writing(
      allowed: Allowed[Permission.SettingsWrite],
      reading: Allowed[Permission.SettingsRead],
      transport: Fetcher
  ):
    private given Allowed[Permission.SettingsWrite] = allowed
    val save: Request[(Bundle.Digest, Merge.Session.Change), Merge.Session] =
      Request.of(MergeOperations, MergeOperations.Save, transport)
    val upload: Request[Unit, Bundle.Upload] = Request.of(BundleOperations, BundleOperations.Upload, transport)
    val apply: Request[Merge.Apply.Request, Merge.Apply] = Request.of(MergeOperations, MergeOperations.Apply, transport)
    val follow: Request[JobInfo.Id, Merge.Apply] =
      Request.of(MergeOperations, MergeOperations.Applied, transport)(using reading)

  final case class Choice(alternative: Merge.Issue.Alternative, argument: Option[String]) derives CanEqual

  object Choice:
    def of(text: Merge.Text): Option[Choice] =
      val written = LibraryPage.written(text).trim
      val (head, tail) = written.span(_ != ':')
      Merge.Issue.Alternative.values
        .find(alternative => LibraryPage.written(word(alternative)) == head)
        .map(Choice(_, Option(tail.drop(1).trim).filter(_.nonEmpty)))

    def written(choice: Choice): Merge.Text =
      val head = LibraryPage.written(word(choice.alternative))
      choice.argument
        .flatMap(argument => MyLibrary.present[Merge.Text](s"$head:$argument"))
        .getOrElse(word(choice.alternative))

  enum Group derives CanEqual:
    case Open, Decided, Conditional, Defaults, Info

    def title: String = this match
      case Open        => "to decide"
      case Decided     => "decided"
      case Conditional => "conditional — listed now, so no new question appears after a decision"
      case Defaults    => "defaults — applied unless changed"
      case Info        => "information"

  enum Who derives CanEqual:
    case Here, Bundle

    def word: String = this match
      case Here   => "here"
      case Bundle => "bundle"

    def mark: Class = this match
      case Here   => Class.MergeHere
      case Bundle => Class.MergeBundle

    def side: Class = this match
      case Here   => Class.MergeLeft
      case Bundle => Class.MergeRight

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    def of(percent: Double): Share = carry(percent)

  def empty: Merge.Resolution = Merge.Resolution(Vector.empty, Merge.Policy(None), None)

  def dateLength: Int = 10

  def idLength: Int = 8

  def loading[A](state: Loaded[A]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  def chosen(target: EventTarget): Option[File] = target match
    case input: HTMLInputElement =>
      val picked = Option(input.files).flatMap(files => Option(files.item(0)))
      input.value = ""
      picked
    case _ => None

  def said(problems: Vector[Problem]): String =
    problems.map(problem => LibraryPage.written(problem.text)).mkString("; ")

  def keyNeeded(what: String): HtmlElement =
    p(Classes.of(Class.Muted), s"A key that may change settings is needed to $what.")

  def number(count: Merge.Count): Int = LibraryPage.written(count).toIntOption.getOrElse(0)

  def counted(n: Int, one: String): String = s"${ListRange.grouped(n)} $one${if n == 1 then "" else "s"}"

  def changes(count: Merge.Count): String = counted(number(count), "change")

  def seconds(elapsed: Merge.Apply.Elapsed): String =
    LibraryPage.written(elapsed).toLongOption.fold("…")(ms => Duration.ofMillis(ms).toSeconds.toString)

  def scored(score: Merge.Score): String =
    LibraryPage
      .written(score)
      .toDoubleOption
      .fold("")(value => s" · score ${BigDecimal(value).setScale(1, BigDecimal.RoundingMode.HALF_UP).toString}")

  def who(instance: Bundle.Instance): String =
    instance.label.fold(LibraryPage.written(instance.id))(LibraryPage.written(_))

  def summary(shown: Merge.Plan): String =
    val found = shown.matches
    s" · ${counted(number(found.sources), "source")}: ${LibraryPage.written(found.byUid)} the same record · " +
      s"${LibraryPage.written(found.byLedger)} by ledger · ${LibraryPage.written(found.byStrongKey)} by DOI/file/ISBN · " +
      s"${LibraryPage.written(found.byScore)} by score · ${LibraryPage.written(found.unmatched)} new · " +
      s"${changes(shown.changes)} to write"

  def groupOf(issue: Merge.Issue): Group =
    if issue.condition.isDefined then Group.Conditional
    else
      issue.severity match
        case Merge.Issue.Severity.Blocking => if issue.decision.isEmpty then Group.Open else Group.Decided
        case Merge.Issue.Severity.Default  => Group.Defaults
        case Merge.Issue.Severity.Info     => Group.Info

  def groupClass(group: Group): Class = group match
    case Group.Open        => Class.MergeOpen
    case Group.Decided     => Class.MergeClosed
    case Group.Conditional => Class.MergeConditional
    case Group.Defaults    => Class.MergeDefaults
    case Group.Info        => Class.MergeInformation

  final case class Section(group: Group, issues: Vector[Merge.Issue])

  def grouped(issues: Vector[Merge.Issue]): Vector[Section] =
    Group.values.toVector.map(group => Section(group, issues.filter(groupOf(_) == group))).filter(_.issues.nonEmpty)

  def open(shown: Merge.Plan): Vector[Merge.Issue] =
    shown.issues.filter(issue =>
      issue.severity == Merge.Issue.Severity.Blocking && issue.condition.isEmpty && issue.decision.isEmpty
    )

  def counter(shown: Merge.Plan): (Int, Int) =
    val blocking =
      shown.issues.filter(issue => issue.severity == Merge.Issue.Severity.Blocking && issue.condition.isEmpty)
    (blocking.count(_.decision.isEmpty), blocking.size)

  def filtered(issues: Vector[Merge.Issue], text: String): Vector[Merge.Issue] =
    val wanted = text.trim.toLowerCase(Locale.ROOT)
    if wanted.isEmpty then issues
    else
      issues.filter(issue =>
        (Vector(
          LibraryPage.written(issue.id),
          kindWord(issue.kind),
          LibraryPage.written(issue.title),
          entityWord(issue.entity)
        ) ++ issue.left.map(side => LibraryPage.written(side.label)) ++
          issue.right.map(side => LibraryPage.written(side.label)))
          .exists(_.toLowerCase(Locale.ROOT).contains(wanted))
      )

  def decide(
      resolutions: Merge.Resolution,
      issue: Merge.Issue.Id,
      choice: Option[Choice],
      text: Option[Merge.Text]
  ): Merge.Resolution =
    Merge.Resolution(
      (resolutions.resolve.filterNot(_.issue == issue) ++ choice.map(decided =>
        Merge.Answer(
          issue,
          Choice.written(decided),
          text.filter(_ => decided.alternative == Merge.Issue.Alternative.File)
        )
      )).sortBy(answer => LibraryPage.written(answer.issue)),
      resolutions.policy,
      resolutions.bundle
    )

  def overridden(resolutions: Merge.Resolution, read: Merge.Resolution): Merge.Resolution =
    val replaced = read.resolve.map(_.issue).toSet
    Merge.Resolution(
      (resolutions.resolve.filterNot(answer => replaced.contains(answer.issue)) ++ read.resolve)
        .sortBy(answer => LibraryPage.written(answer.issue)),
      read.policy,
      read.bundle.orElse(resolutions.bundle)
    )

  def chosen(resolutions: Merge.Resolution, issue: Merge.Issue.Id): Option[Choice] =
    resolutions.resolve.find(_.issue == issue).flatMap(answer => Choice.of(answer.decision))

  def word(alternative: Merge.Issue.Alternative): Merge.Text = alternative match
    case Merge.Issue.Alternative.Map            => Merge.Text("map")
    case Merge.Issue.Alternative.Both           => Merge.Text("both")
    case Merge.Issue.Alternative.RenameLeft     => Merge.Text("rename-left")
    case Merge.Issue.Alternative.RenameRight    => Merge.Text("rename-right")
    case Merge.Issue.Alternative.KeepLeft       => Merge.Text("keep-left")
    case Merge.Issue.Alternative.KeepRight      => Merge.Text("keep-right")
    case Merge.Issue.Alternative.Concat         => Merge.Text("concat")
    case Merge.Issue.Alternative.Hull           => Merge.Text("hull")
    case Merge.Issue.Alternative.File           => Merge.Text("file")
    case Merge.Issue.Alternative.Merge          => Merge.Text("merge")
    case Merge.Issue.Alternative.KeepUnanchored => Merge.Text("keep-unanchored")
    case Merge.Issue.Alternative.Drop           => Merge.Text("drop")

  def describe(alternative: Merge.Issue.Alternative): String = alternative match
    case Merge.Issue.Alternative.KeepLeft       => "keep this collection's"
    case Merge.Issue.Alternative.KeepRight      => "take the bundle's"
    case Merge.Issue.Alternative.Both           => "keep both"
    case Merge.Issue.Alternative.Concat         => "join both texts"
    case Merge.Issue.Alternative.Hull           => "the span covering both"
    case Merge.Issue.Alternative.Map            => "one source, under"
    case Merge.Issue.Alternative.RenameRight    => "keep both, the bundle's under a new key"
    case Merge.Issue.Alternative.RenameLeft     => "keep both, this collection's under a new key"
    case Merge.Issue.Alternative.File           => "the merged text, as edited here"
    case Merge.Issue.Alternative.Merge          => "make them one"
    case Merge.Issue.Alternative.Drop           => "drop it"
    case Merge.Issue.Alternative.KeepUnanchored => "keep it without a place in the text"

  def kindWord(kind: Merge.Issue.Kind): String = kind match
    case Merge.Issue.Kind.SameWork                => "same work"
    case Merge.Issue.Kind.CitekeyCollision        => "citekey collision"
    case Merge.Issue.Kind.DoiDiffers              => "doi differs"
    case Merge.Issue.Kind.YearDiffers             => "year differs"
    case Merge.Issue.Kind.StatusDiffers           => "status differs"
    case Merge.Issue.Kind.TitleDiffers            => "title differs"
    case Merge.Issue.Kind.AuthorsDiffers          => "authors differs"
    case Merge.Issue.Kind.SummaryDiffers          => "summary differs"
    case Merge.Issue.Kind.NotesDiffers            => "notes differs"
    case Merge.Issue.Kind.PeriodDiffers           => "period differs"
    case Merge.Issue.Kind.BodyDiffers             => "body differs"
    case Merge.Issue.Kind.ChangedBothSides        => "changed both sides"
    case Merge.Issue.Kind.DeletedThereChangedHere => "deleted there changed here"
    case Merge.Issue.Kind.ArticleDiverged         => "article diverged"
    case Merge.Issue.Kind.LabelTaken              => "label taken"
    case Merge.Issue.Kind.AliasConflict           => "alias conflict"
    case Merge.Issue.Kind.FindingNearDuplicate    => "finding near duplicate"
    case Merge.Issue.Kind.AttestationUnanchored   => "attestation unanchored"
    case Merge.Issue.Kind.PlaceDiffers            => "place differs"
    case Merge.Issue.Kind.NamedPeriodDiffers      => "named period differs"
    case Merge.Issue.Kind.GoalPlanDiffers         => "goal plan differs"

  def entityWord(entity: Merge.Issue.Entity): String = entity match
    case Merge.Issue.Entity.Source         => "source"
    case Merge.Issue.Entity.Finding        => "finding"
    case Merge.Issue.Entity.Article        => "article"
    case Merge.Issue.Entity.ArticleVersion => "article-version"
    case Merge.Issue.Entity.Asset          => "asset"
    case Merge.Issue.Entity.AssetLink      => "asset-link"
    case Merge.Issue.Entity.Attestation    => "attestation"
    case Merge.Issue.Entity.Event          => "event"
    case Merge.Issue.Entity.Goal           => "goal"
    case Merge.Issue.Entity.QueueItem      => "queue-item"
    case Merge.Issue.Entity.Place          => "place"
    case Merge.Issue.Entity.Period         => "period"

  def severityWord(severity: Merge.Issue.Severity): String = severity match
    case Merge.Issue.Severity.Blocking => "blocking"
    case Merge.Issue.Severity.Default  => "default"
    case Merge.Issue.Severity.Info     => "info"

  def decidedWord(by: Merge.Issue.DecidedBy): String = by match
    case Merge.Issue.DecidedBy.Resolution => "resolution"
    case Merge.Issue.DecidedBy.Policy     => "policy"
    case Merge.Issue.DecidedBy.Default    => "default"
    case Merge.Issue.DecidedBy.Remembered => "remembered"

  def outcomeWord(outcome: Merge.Plan.Outcome): String = outcome match
    case Merge.Plan.Outcome.AutoMerge     => "auto-merge"
    case Merge.Plan.Outcome.NeedsDecision => "needs-decision"
    case Merge.Plan.Outcome.New           => "new"
    case Merge.Plan.Outcome.DeletedHere   => "deleted-here"

  def fieldOf(kind: Merge.Issue.Kind): Option[String] = kind match
    case Merge.Issue.Kind.StatusDiffers                                => Some("status")
    case Merge.Issue.Kind.TitleDiffers                                 => Some("title")
    case Merge.Issue.Kind.AuthorsDiffers                               => Some("authors")
    case Merge.Issue.Kind.YearDiffers                                  => Some("year")
    case Merge.Issue.Kind.DoiDiffers                                   => Some("DOI")
    case Merge.Issue.Kind.SummaryDiffers                               => Some("summary")
    case Merge.Issue.Kind.NotesDiffers                                 => Some("notes")
    case Merge.Issue.Kind.PeriodDiffers                                => Some("period")
    case Merge.Issue.Kind.BodyDiffers                                  => Some("OCR body")
    case Merge.Issue.Kind.SameWork | Merge.Issue.Kind.CitekeyCollision => Some("citekey")
    case Merge.Issue.Kind.NamedPeriodDiffers                           => Some("span")
    case Merge.Issue.Kind.GoalPlanDiffers                              => Some("plan")
    case Merge.Issue.Kind.ChangedBothSides | Merge.Issue.Kind.DeletedThereChangedHere |
        Merge.Issue.Kind.ArticleDiverged | Merge.Issue.Kind.LabelTaken | Merge.Issue.Kind.AliasConflict |
        Merge.Issue.Kind.FindingNearDuplicate | Merge.Issue.Kind.AttestationUnanchored |
        Merge.Issue.Kind.PlaceDiffers =>
      None

  def resultOf(issue: Merge.Issue, field: Merge.Issue.Field, decided: Option[Choice]): Option[Either[String, String]] =
    if !fieldOf(issue.kind).contains(LibraryPage.written(field.field)) then None
    else
      val left = field.left.map(LibraryPage.written(_))
      val right = field.right.map(LibraryPage.written(_))
      val argument = decided.flatMap(_.argument)
      Some(decided.map(_.alternative) match
        case Some(Merge.Issue.Alternative.KeepLeft)  => Right(left.getOrElse("—"))
        case Some(Merge.Issue.Alternative.KeepRight) => Right(right.getOrElse("—"))
        case Some(Merge.Issue.Alternative.Concat)    => Right(Vector(left, right).flatten.mkString("\n\n"))
        case Some(Merge.Issue.Alternative.Hull)      => Right("the span covering both")
        case Some(Merge.Issue.Alternative.Map)       => Right(argument.getOrElse("—"))
        case Some(Merge.Issue.Alternative.Both)      =>
          Right("two records: " + Vector(left, right).flatten.mkString(" and "))
        case Some(Merge.Issue.Alternative.RenameRight) =>
          Right(s"${left.getOrElse("—")} here, ${argument.getOrElse("—")} for the bundle's")
        case Some(Merge.Issue.Alternative.RenameLeft) =>
          Right(s"${argument.getOrElse("—")} here, ${right.getOrElse("—")} for the bundle's")
        case Some(
              other @ (Merge.Issue.Alternative.File | Merge.Issue.Alternative.Merge |
              Merge.Issue.Alternative.KeepUnanchored | Merge.Issue.Alternative.Drop)
            ) =>
          Right(LibraryPage.written(word(other)))
        case None => Left("to decide"))

  def rows(fields: Vector[Merge.Issue.Field]): Vector[(Merge.Issue.Field, Boolean)] =
    val (differ, same) =
      fields
        .filter(field => field.left.isDefined || field.right.isDefined)
        .partition(field => field.left != field.right)
    differ.map(_ -> true) ++ same.map(_ -> false)

  def markedText(text: Merge.Issue.Comparison): String =
    text.hunks
      .flatMap { hunk =>
        val left = hunk.left.map(LibraryPage.written(_))
        if hunk.conflict == Merge.Conflict(literal = false) then left
        else
          (("<<<<<<< here" +: left) ++
            (if hunk.base.nonEmpty then "||||||| common version" +: hunk.base.map(LibraryPage.written(_))
             else Vector.empty) ++
            ("=======" +: hunk.right.map(LibraryPage.written(_)))) :+ ">>>>>>> bundle"
      }
      .mkString("\n")

  def hasMarkers(text: String): Boolean =
    text.linesIterator.exists(line => line.startsWith("<<<<<<< ") || line == "=======" || line.startsWith(">>>>>>> "))

  def fileName(issue: Merge.Issue): String =
    s"merged/${issue.left.orElse(issue.right).fold(LibraryPage.written(issue.id))(side => LibraryPage.written(side.label))}.md"

  def applicable(shown: Merge.Plan): Boolean =
    open(shown).isEmpty && shown.problems.isEmpty && shown.resolutionErrors.isEmpty && number(shown.changes) > 0

  def signed(year: Year): Long = LibraryPage.written(year).toLongOption.getOrElse(0L)

  def bar(range: Merge.Issue.Span, low: Year, high: Year): (Double, Double) =
    val width = max(1L, signed(high) - signed(low)).toDouble
    val start = signed(range.start.getOrElse(low))
    val end = signed(range.end.getOrElse(high))
    val percent = 100.0
    (percent * (start - signed(low)) / width, max(1.0, percent * (end - start) / width))

  def axis(ranges: Vector[Merge.Issue.Span]): Option[(Year, Year)] =
    val ends = ranges.flatMap(range => range.start.toVector ++ range.end.toVector).map(signed)
    Option.when(ends.nonEmpty) {
      val (low, high) = (ends.min, ends.max)
      val margin = max(10L, (high - low) / 10)
      (
        MyLibrary.present[Year]((low - margin).toString).getOrElse(Year(0L)),
        MyLibrary.present[Year]((high + margin).toString).getOrElse(Year(0L))
      )
    }

  def openPeriod(range: Merge.Issue.Span): String =
    s"${range.start.fold("…")(_.reckoned)}–${range.end.fold("…")(_.reckoned)}"
