package com.histmersion
package web.windows

import api.automation.agents.RunInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.library.Citekey
import api.library.acquisition.Worklist
import api.library.sources.Source.Title
import api.research.articles.Slug
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.shell.Preview

import io.github.iltotore.iron.constraint.any.Pure

enum WindowKey derives CanEqual:
  case Source(citekey: Citekey)
  case Article(slug: Slug)
  case Graph(citekey: Citekey)
  case EditSource(citekey: Citekey)
  case Jobs
  case Upload
  case UploadFor(item: Worklist.Id)
  case Acquire
  case Tasks
  case Log
  case ApiKey
  case About
  case Runs
  case Models
  case Approvals
  case Goals
  case GoalBoard
  case GoalPage(slug: Goal.Slug)
  case Merge
  case Managers
  case Run(id: RunInfo.Id)
  case Manager(id: ManagerInfo.Id)

  def page: Option[String] = this match
    case Source(citekey) => Some(Preview.Item.Source(citekey).address)
    case Article(slug)   => Some(Preview.Item.Article(slug).address)
    case Graph(_) | EditSource(_) | Jobs | Upload | UploadFor(_) | Acquire | Tasks | Log | ApiKey | About | Runs |
        Models | Approvals | Goals | GoalBoard | GoalPage(_) | Merge | Managers | Run(_) | Manager(_) =>
      None

  def wire: String = this match
    case Run(id)             => s"run:${WindowKey.written(id)}"
    case Manager(id)         => s"manager:${WindowKey.written(id)}"
    case Source(citekey)     => s"source:${WindowKey.written(citekey)}"
    case Article(slug)       => s"article:${WindowKey.written(slug)}"
    case Graph(citekey)      => s"graph:${WindowKey.written(citekey)}"
    case EditSource(citekey) => s"edit:${WindowKey.written(citekey)}"
    case GoalPage(slug)      => s"goal:${WindowKey.written(slug)}"
    case Jobs                => "jobs"
    case Upload              => "upload"
    case UploadFor(item)     => s"upload:${WindowKey.written(item)}"
    case Acquire             => "acquire"
    case Tasks               => "tasks"
    case Log                 => "log"
    case ApiKey              => "key"
    case About               => "about"
    case Runs                => "runs"
    case Models              => "models"
    case Approvals           => "approvals"
    case Goals               => "goals"
    case GoalBoard           => "goal-board"
    case Merge               => "merge"
    case Managers            => "managers"

  def title: String = this match
    case Source(_)     => "Source"
    case Article(_)    => "Article"
    case Graph(_)      => "Citation graph"
    case EditSource(_) => "Edit a source"
    case Jobs          => "Background jobs"
    case Upload        => "Upload for OCR"
    case UploadFor(_)  => "Upload for OCR"
    case Acquire       => "To acquire"
    case Tasks         => "Backlog"
    case Log           => "Worklog"
    case ApiKey        => "API key"
    case About         => "About Histmersion"
    case Runs          => "Agent runs"
    case Models        => "AI models and limits"
    case Approvals     => "Approvals"
    case Goals         => "Research goals"
    case GoalBoard     => "Goal board"
    case GoalPage(_)   => "Goal"
    case Merge         => "Merge another collection"
    case Managers      => "Agent managers"
    case Run(_)        => "Agent run"
    case Manager(_)    => "Agent manager"

object WindowKey:
  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]:
    def graph(title: Title): Caption =
      val caption = lift.rewrapped(title)
      carry(s"Citation graph · ${unwrap(caption)}")

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  private def subject[T](text: String)(using dom: DomValue[T]): Option[T] =
    Option.when(text.nonEmpty)(text).flatMap(present => dom.read(present).toOption)

  def parse(wire: String): Option[WindowKey] =
    val trimmed = wire.trim
    trimmed.split(":", 2).toVector match
      case Vector("source", citekey) => subject[Citekey](citekey).map(Source(_))
      case Vector("article", slug)   => subject[Slug](slug).map(Article(_))
      case Vector("graph", citekey)  => subject[Citekey](citekey).map(Graph(_))
      case Vector("edit", citekey)   => subject[Citekey](citekey).map(EditSource(_))
      case Vector("goal", slug)      => subject[Goal.Slug](slug).map(GoalPage(_))
      case Vector("jobs")            => Some(Jobs)
      case Vector("upload")          => Some(Upload)
      case Vector("upload", item)    => subject[Worklist.Id](item).map(UploadFor(_))
      case Vector("acquire")         => Some(Acquire)
      case Vector("tasks")           => Some(Tasks)
      case Vector("log")             => Some(Log)
      case Vector("key")             => Some(ApiKey)
      case Vector("about")           => Some(About)
      case Vector("runs")            => Some(Runs)
      case Vector("models")          => Some(Models)
      case Vector("approvals")       => Some(Approvals)
      case Vector("goals")           => Some(Goals)
      case Vector("goal-board")      => Some(GoalBoard)
      case Vector("merge")           => Some(Merge)
      case Vector("managers")        => Some(Managers)
      case Vector("run", id)         => subject[RunInfo.Id](id).map(Run(_))
      case Vector("manager", id)     => subject[ManagerInfo.Id](id).map(Manager(_))
      case _                         => None
