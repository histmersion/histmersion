package com.histmersion
package web.library

import api.data.exchange.{Bundle, BundleOperations, Merge, MergeMarkdown, MergeOperations}
import api.kernel.Html
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.Delay
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, HtmlSink}
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.HTMLInputElement

final class MergeForm(held: Entitlements, transport: Fetcher, poll: UiConfig.Millis):
  def element: HtmlElement = held.allowed[Permission.SettingsRead].fold(Sidebar.refused)(reading)

  private def reading(allowed: Allowed[Permission.SettingsRead]): HtmlElement =
    given Allowed[Permission.SettingsRead] = allowed
    val plan = Request.of(MergeOperations, MergeOperations.Plan, transport)
    val session = Request.of(MergeOperations, MergeOperations.Session, transport)
    val history = Request.of(MergeOperations, MergeOperations.List, transport)
    val resolutions = Request.of(MergeOperations, MergeOperations.Resolutions, transport)
    val digest: Var[Option[Bundle.Digest]] = Var(None)
    val decisions: Var[Merge.Resolution] = Var(MergeForm.empty)
    val expected: Var[Option[Bundle.Time]] = Var(None)
    val current: Var[Option[Merge.Plan]] = Var(None)
    val imported: Var[Option[Merge.Resolution.Text]] = Var(None)
    val work = Var(MergeForm.Work.Ready)
    def replan(): Unit = digest.now().foreach { bundle =>
      current.set(None)
      plan.run(Merge.Plan.Request(bundle, Some(decisions.now()), None, None, None, None))
    }
    def chooseBundle(bundle: Bundle.Digest): Unit =
      digest.set(Some(bundle))
      expected.set(None)
      decisions.set(MergeForm.empty)
      current.set(None)
      work.set(MergeForm.Work.Loading)
      session.run(bundle)
    div(
      Classes.of(Class.MergePane),
      h2("Merge another collection"),
      form(
        Classes.of(Class.Toolbar),
        input(
          Classes.of(Class.Field),
          aria.label := "Bundle digest",
          disabled <-- work.signal.map(_ != MergeForm.Work.Ready),
          controlled(
            value <-- digest.signal.map(_.fold("")(LibraryPage.written(_))),
            onInput.mapToValue --> { raw =>
              digest.set(MyLibrary.present[Bundle.Digest](raw))
              current.set(None)
            }
          )
        ),
        button(
          Classes.of(Class.Btn),
          typ := "submit",
          "Plan merge",
          disabled <-- digest.signal
            .combineWith(work.signal)
            .map((bundle, active) => bundle.isEmpty || active != MergeForm.Work.Ready)
        ),
        onSubmit.preventDefault --> (_ => digest.now().foreach(chooseBundle))
      ),
      held.allowed[Permission.SettingsWrite].fold(emptyNode) { writable =>
        given Allowed[Permission.SettingsWrite] = writable
        val upload = Request.of(BundleOperations, BundleOperations.Upload, transport)
        div(
          label(
            "Bundle file",
            input(
              Classes.of(Class.Field),
              typ := "file",
              disabled <-- work.signal.map(_ != MergeForm.Work.Ready),
              onChange --> { event =>
                event.target match
                  case input: HTMLInputElement =>
                    Option(input.files).flatMap(files => Option(files.item(0))).foreach(file => upload.upload((), file))
                  case _ => ()
              }
            )
          ),
          MergeForm.status(upload),
          upload.state --> {
            case Loaded.Ready(bundle) if bundle.problems.isEmpty => chooseBundle(bundle.sha256)
            case Loaded.Ready(_) | Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled |
                Loaded.Unreachable(_) =>
              ()
          },
          children <-- upload.state.map(
            _.shown.toVector
              .flatMap(_.problems)
              .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), LibraryPage.written(problem.text)))
          )
        )
      },
      MergeForm.status(plan),
      MergeForm.status(session),
      MergeForm.status(resolutions),
      session.state --> {
        case Loaded.Ready(saved) =>
          expected.set(saved.updatedAt); decisions.set(saved.resolutions); work.set(MergeForm.Work.Ready); replan()
        case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => work.set(MergeForm.Work.Ready)
        case Loaded.Idle | Loaded.Loading(_)                           => ()
      },
      resolutions.state --> {
        case Loaded.Ready(parsed) => decisions.set(parsed); replan()
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      plan.state --> {
        case Loaded.Ready(shown) => current.set(Some(shown))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      form(
        Classes.of(Class.LibraryEditor),
        label(
          "Resolution file",
          textArea(
            Classes.of(Class.Field),
            disabled <-- work.signal.map(_ != MergeForm.Work.Ready),
            onInput.mapToValue --> (raw =>
              imported.set(
                Option
                  .when(raw.trim.nonEmpty)(raw)
                  .flatMap(text => summon[DomValue[Merge.Resolution.Text]].read(text).toOption)
              )
            )
          )
        ),
        button(
          Classes.of(Class.Btn),
          typ := "submit",
          "Read resolutions",
          disabled <-- imported.signal
            .combineWith(work.signal)
            .map((text, active) => text.isEmpty || active != MergeForm.Work.Ready)
        ),
        onSubmit.preventDefault --> (_ => imported.now().foreach(resolutions.run))
      ),
      child <-- current.signal.map(_.fold(div()) { shown =>
        div(
          h3(s"Plan ${LibraryPage.written(shown.planHash)}"),
          p(s"${LibraryPage.written(shown.changes)} changes · ${LibraryPage.written(shown.resolved)} resolutions"),
          shown.info.map(text => p(LibraryPage.written(text))),
          detailsTag(summaryTag("Resolution template"), pre(LibraryPage.written(shown.template))),
          (shown.problems ++ shown.resolutionErrors).map(problem =>
            p(Classes.of(Class.Status, Class.StatusFailed), LibraryPage.written(problem.text))
          ),
          ul(shown.sources.map(source => li(LibraryPage.written(source.rightCitekey), " · ", source.outcome.toString))),
          shown.issues.map(issue =>
            div(
              Classes.of(Class.MergeIssue),
              h3(LibraryPage.written(issue.title)),
              issue.why.map(text => p(LibraryPage.written(text))),
              issue.left.map(side => pre(side.lines.map(LibraryPage.written(_)).mkString("\n"))),
              issue.right.map(side => pre(side.lines.map(LibraryPage.written(_)).mkString("\n"))),
              select(
                Classes.of(Class.Field),
                disabled <-- work.signal.map(_ != MergeForm.Work.Ready),
                aria.label := s"Resolution for ${LibraryPage.written(issue.id)}",
                option(value := "", "Use the default decision"),
                issue.options.map(choice =>
                  option(value := LibraryPage.written(MergeForm.word(choice)), choice.toString)
                ),
                value := issue.decision.fold("")(LibraryPage.written(_)),
                onChange.mapToValue --> { raw =>
                  val next = MergeForm.deciding(decisions.now(), issue.id, MyLibrary.present[Merge.Text](raw))
                  decisions.set(next)
                  replan()
                }
              )
            )
          ),
          held
            .allowed[Permission.SettingsWrite]
            .fold(emptyNode)(writable =>
              writing(shown, digest, decisions, expected, work, replan, () => history.run(None), writable)
            )
        )
      }),
      h3("Merge history"),
      MergeForm.status(history),
      div(
        Classes.of(Class.ReadingText),
        HtmlSink(history.state.map(_.shown.fold(Html.empty)(rows => NoteMarkup.of(MergeMarkdown.list(rows))))).bound
      ),
      onMountCallback(_ => history.run(None))
    )

  private def writing(
      shown: Merge.Plan,
      digest: Var[Option[Bundle.Digest]],
      decisions: Var[Merge.Resolution],
      expected: Var[Option[Bundle.Time]],
      work: Var[MergeForm.Work],
      replan: () => Unit,
      refresh: () => Unit,
      allowed: Allowed[Permission.SettingsWrite]
  )(using Allowed[Permission.SettingsRead]): HtmlElement =
    given Allowed[Permission.SettingsWrite] = allowed
    val save = Request.of(MergeOperations, MergeOperations.Save, transport)
    val apply = Request.of(MergeOperations, MergeOperations.Apply, transport)
    val follow = Request.of(MergeOperations, MergeOperations.Applied, transport)
    val job: Var[Option[Merge.Apply]] = Var(None)
    def received(answer: Merge.Apply): Unit =
      job.set(Some(answer))
      if answer.state != Merge.Apply.State.Running then
        work.set(MergeForm.Work.Ready)
        refresh()
    div(
      Classes.of(Class.Toolbar),
      MergeForm.status(save),
      MergeForm.status(apply),
      MergeForm.status(follow),
      save.state --> {
        case Loaded.Ready(saved) => expected.set(saved.updatedAt)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      apply.state --> {
        case Loaded.Ready(answer)                                      => received(answer)
        case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => work.set(MergeForm.Work.Ready)
        case Loaded.Idle | Loaded.Loading(_)                           => ()
      },
      follow.state --> {
        case Loaded.Ready(answer) => received(answer)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      Delay.ticking(Delay.configured(poll)) --> (_ =>
        job.now().filter(_.state == Merge.Apply.State.Running).foreach(active => follow.run(active.job))
      ),
      button(
        Classes.of(Class.Btn),
        "Save decisions",
        disabled <-- work.signal.map(_ != MergeForm.Work.Ready),
        onClick --> (_ =>
          digest.now().foreach(bundle => save.run((bundle, Merge.Session.Change(expected.now(), decisions.now()))))
        )
      ),
      button(
        Classes.of(Class.Btn),
        "Plan again",
        disabled <-- work.signal.map(_ != MergeForm.Work.Ready),
        onClick --> (_ => replan())
      ),
      button(
        Classes.of(Class.Btn),
        "Apply this plan",
        disabled <-- work.signal.map(active => shown.ok != Bundle.Ok(literal = true) || active != MergeForm.Work.Ready),
        onClick --> (_ =>
          digest
            .now()
            .foreach { bundle =>
              work.set(MergeForm.Work.Applying)
              apply.run(Merge.Apply.Request(bundle, shown.planHash, Some(decisions.now()), None, None, None))
            }
        )
      ),
      p(
        Classes.of(Class.Status),
        child.text <-- job.signal.map(
          _.fold("")(active => s"${MergeForm.stateWord(active.state)}: ${LibraryPage.written(active.job)}")
        )
      ),
      children <-- job.signal.map(
        _.toVector
          .flatMap(_.problems.toVector.flatMap(_.toVector))
          .map(problem => p(Classes.of(Class.Status, Class.StatusFailed), LibraryPage.written(problem.text)))
      )
    )

object MergeForm:
  enum Work derives CanEqual:
    case Ready, Loading, Applying

  def stateWord(state: Merge.Apply.State): String = state match
    case Merge.Apply.State.Running     => "Running"
    case Merge.Apply.State.Done        => "Done"
    case Merge.Apply.State.Failed      => "Failed"
    case Merge.Apply.State.Interrupted => "Interrupted"

  def empty: Merge.Resolution = Merge.Resolution(Vector.empty, Merge.Policy(None), None)

  def deciding(resolutions: Merge.Resolution, id: Merge.Issue.Id, decision: Option[Merge.Text]): Merge.Resolution =
    Merge.Resolution(
      resolutions.resolve.filterNot(_.issue == id) ++ decision.map(value => Merge.Answer(id, value, None)),
      resolutions.policy,
      resolutions.bundle
    )

  def word(choice: Merge.Issue.Alternative): Merge.Text = choice match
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

  def status[I, O](request: Request[I, O]): HtmlElement = p(
    Classes.bound(request.state.map(Sidebar.statusClasses)),
    child.text <-- request.state.map(Sidebar.line[O](_ => ""))
  )
