package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.Citekey
import api.library.acquisition.{AcquisitionOperations, Worklist}
import api.library.ingest.{Ingest, IngestOperations}
import api.library.search.Facet
import api.library.sources.Source
import kernel.boundary.dom.DomValue
import web.explore.{Delay, Filter}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.widgets.{ChipInput, Icon}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{File, HTMLInputElement}

import java.nio.ByteBuffer

import scala.scalajs.js.typedarray.Int8Array

final class UploadForm(
    allowed: Allowed[Permission.LibraryWrite],
    held: Entitlements,
    transport: Fetcher,
    open: WindowKey => Unit,
    suggest: Delay,
    preset: Option[Worklist.Id]
):
  private given Allowed[Permission.LibraryWrite] = allowed
  private val request: Request[
    (
        (
            Option[Citekey],
            Option[Ingest.Name],
            Option[Ingest.Quality],
            Option[Ingest.Force],
            Option[Ingest.Item],
            Vector[Ingest.Part]
        ),
        Ingest.Described
    ),
    Ingest.Accepted
  ] = Request.of(IngestOperations, IngestOperations.Upload, transport)
  private val file: Var[Option[File]] = Var(None)
  private val citekey: Var[String] = Var("")
  private val title: Var[String] = Var("")
  private val authors: Var[String] = Var("")
  private val year: Var[String] = Var("")
  private val doi: Var[String] = Var("")
  private val careful: Var[Boolean] = Var(false)
  private val forced: Var[Boolean] = Var(false)
  private val item: Var[Option[Worklist]] = Var(None)
  private val pickText: Var[String] = Var("")
  private val openItems: Var[Vector[Worklist]] = Var(Vector.empty)
  private val dragging: Var[Boolean] = Var(false)
  private val preparing: Var[UploadForm.State] = Var(UploadForm.State.Ready)
  private val linked: Var[Option[Worklist.Id]] = Var(None)

  def element: HtmlElement = div(
    Classes.of(Class.AddForm, Class.UploadPane),
    picker,
    label(
      Classes.of(Class.UploadDrop),
      Classes.when(dragging.signal, Class.UploadDragging),
      onDragOver.preventDefault --> (_ => dragging.set(true)),
      onDragEnter.preventDefault --> (_ => dragging.set(true)),
      onDragLeave --> (_ => dragging.set(false)),
      onDrop.preventDefault --> { event =>
        dragging.set(false)
        Option(event.dataTransfer)
          .flatMap(data => Option(data.files))
          .flatMap(files => Option(files.item(0)))
          .foreach(choose)
      },
      Icon.Upload.element,
      child.text <-- file.signal.map {
        case Some(chosen) => s" ${chosen.name} · ${UploadForm.size(chosen.size)}"
        case None         => " drop a PDF or EPUB here, or click to choose one"
      },
      input(
        typ := "file",
        Classes.of(Class.UploadFile),
        accept := ".pdf,.epub,.djvu,.docx,.html,.txt,application/pdf",
        onChange --> { event =>
          event.target match
            case input: HTMLInputElement =>
              Option(input.files).flatMap(files => Option(files.item(0))).foreach(choose)
              input.value = ""
            case _ => ()
        }
      )
    ),
    child.maybe <-- item.signal.map(
      _.map(chosen =>
        div(
          Classes.of(Class.UploadNote, Class.Muted),
          s"For acquisition item ${LibraryPage.written(chosen.id)} — the OCR job ticks it off as ingested when it succeeds. ",
          a(href := "#", "don't link it", onClick.preventDefault --> (_ => item.set(None)))
        )
      )
    ),
    field(caption = "citekey", typed = citekey, hint = "e.g. anthony2007_horse"),
    field(caption = "title", typed = title, hint = "optional — read from the document otherwise"),
    held
      .allowed[Permission.LibraryRead]
      .fold(field(caption = "authors", typed = authors, hint = "add authors, separated by ;"))(reading =>
        div(
          Classes.of(Class.UploadField),
          span("authors"),
          ChipInput(
            transport,
            ChipInput.Look(
              field = Facet.Field("authors"),
              caption = "authors",
              placeholder = "add an author…",
              scope = Filter.none.asked(limit = None, offset = None)
            ),
            suggest,
            authors.signal.map(typed => UploadForm.authors(typed).flatMap(ChipInput.Entry.typed)),
            entries => authors.set(entries.map(ChipInput.written(_)).mkString("; "))
          )(using reading).element
        )
      ),
    div(
      Classes.of(Class.UploadPair),
      field(caption = "year", typed = year, hint = "e.g. 2007"),
      field(caption = "DOI", typed = doi, hint = "10.…")
    ),
    div(
      Classes.of(Class.UploadChecks),
      check("slower, higher-quality OCR", careful),
      check("store it even if the same file is already stored under another citekey", forced)
    ),
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      child.text <-- request.state.map(Sidebar.line[Ingest.Accepted](_ => ""))
    ),
    p(
      Classes.of(Class.Status),
      child.text <-- preparing.signal.map {
        case UploadForm.State.Ready   => ""
        case UploadForm.State.Reading => "Reading the file…"
        case UploadForm.State.Failed  => "The file could not be read. Choose it again."
      }
    ),
    child.maybe <-- request.sent.map(
      _.map(share =>
        div(
          Classes.of(Class.UploadProgress),
          progressTag(maxAttr := "1", value := share.fraction.toString),
          span(Classes.of(Class.Muted), UploadForm.uploading(share))
        )
      )
    ),
    request.state --> {
      case Loaded.Ready(_) =>
        file.set(None)
        Vector(citekey, title, authors, year, doi, pickText).foreach(_.set(""))
        item.set(None)
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
    },
    child.maybe <-- request.state.map(_.shown).combineWith(linked.signal).map { (accepted, ticked) =>
      accepted.map(done =>
        p(
          Classes.of(Class.UploadOk),
          s"Uploaded — OCR job ${LibraryPage.written(done.jobId).take(8)} is ${LibraryPage.written(done.status)} for ",
          code(LibraryPage.written(done.citekey)),
          ". Follow it in ",
          a(href := "#", "background jobs", onClick.preventDefault --> (_ => open(WindowKey.Jobs))),
          ".",
          ticked.map(id => s" Acquisition item ${LibraryPage.written(id)} is ticked off when the job succeeds.")
        )
      )
    },
    div(
      Classes.of(Class.UploadActions),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnPrimary),
        "upload",
        disabled <-- file.signal
          .combineWith(preparing.signal, request.state)
          .map((chosen, state, sent) => chosen.isEmpty || state == UploadForm.State.Reading || Sidebar.busy(sent)),
        onClick --> (_ => file.now().foreach(send))
      )
    )
  )

  private def picker: HtmlElement =
    held.allowed[Permission.LibraryRead].fold(div()) { readable =>
      given Allowed[Permission.LibraryRead] = readable
      val listing = Request.of(AcquisitionOperations, AcquisitionOperations.List, transport)
      div(
        Classes.of(Class.UploadField),
        listing.state --> {
          case Loaded.Ready(listed) =>
            val waiting = listed.items.filter(UploadForm.waiting)
            openItems.set(waiting)
            if item.now().isEmpty then preset.flatMap(wanted => waiting.find(_.id == wanted)).foreach(fill)
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        label(
          "from the acquisition queue",
          input(
            typ := "search",
            Classes.of(Class.Field),
            listId := "upload-acquire-items",
            placeholder := "optional — type to find an item to fulfil…",
            controlled(
              value <-- pickText.signal,
              onInput.mapToValue --> { typed =>
                ItemReference
                  .picked(typed)
                  .flatMap(id => openItems.now().find(listed => LibraryPage.written(listed.id) == id.toString))
                  .fold(pickText.set(typed)) { chosen =>
                    fill(chosen)
                    pickText.set("")
                  }
              }
            )
          )
        ),
        dataList(
          idAttr := "upload-acquire-items",
          children <-- openItems.signal.map(
            _.map(listed =>
              option(
                value := ItemReference
                  .label(id = LibraryPage.written(listed.id), text = LibraryPage.written(listed.text), max = 110)
              )
            )
          )
        ),
        onMountCallback(_ => listing.run((None, None, None)))
      )
    }

  private def fill(chosen: Worklist): Unit =
    val from = ItemReference.parse(LibraryPage.written(chosen.text))
    val previous = item.now().map(listed => ItemReference.parse(LibraryPage.written(listed.text)))
    val suggested = file.now().flatMap(selected => ItemReference.suggested(selected.name))
    def keep(field: Var[String], filled: ItemReference => Option[String]): Unit =
      field.set(
        UploadForm.kept(
          mine = field.now(),
          previous = previous.flatMap(filled),
          suggested = suggested,
          filled = filled(from)
        )
      )
    keep(citekey, _.citekey)
    keep(title, _.title)
    keep(authors, reference => Option.when(reference.authors.nonEmpty)(reference.authors.mkString("; ")))
    keep(year, _.year.map(_.toString))
    keep(doi, _.doi)
    item.set(Some(chosen))

  private def choose(chosen: File): Unit =
    file.set(Some(chosen))
    if citekey.now().trim.isEmpty then ItemReference.suggested(chosen.name).foreach(citekey.set)

  private def field(caption: String, typed: Var[String], hint: String): HtmlElement =
    div(
      Classes.of(Class.UploadField),
      label(
        caption,
        input(
          typ := "text",
          Classes.of(Class.Field),
          placeholder := hint,
          controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer)
        )
      )
    )

  private def check(caption: String, chosen: Var[Boolean]): HtmlElement =
    label(
      Classes.of(Class.UploadCheck),
      input(typ := "checkbox", controlled(checked <-- chosen.signal, onClick.mapToChecked --> chosen.writer)),
      caption
    )

  private def send(selected: File): Unit =
    preparing.set(UploadForm.State.Reading)
    val _ = selected
      .arrayBuffer()
      .`then`[Unit](buffer =>
        val view = new Int8Array(buffer)
        val received = ByteBuffer.allocate(view.length)
        (0 until view.length).foreach { index =>
          val _ = received.put(view(index))
        }
        val bytes = Ingest.Bytes.received(received.flip())
        val name = summon[DomValue[Ingest.Name]].read(selected.name).toOption
        val acquired = item.now().map(listed => Ingest.Item.lift.rewrapped(listed.id))
        linked.set(item.now().map(_.id))
        preparing.set(UploadForm.State.Ready)
        request.run(
          (
            (
              MyLibrary.present[Citekey](citekey.now()),
              name,
              summon[DomValue[Ingest.Quality]].read(careful.now().toString).toOption,
              summon[DomValue[Ingest.Force]].read(forced.now().toString).toOption,
              acquired,
              Vector(Ingest.Part(Ingest.Part.Name("file"), bytes, name))
            ),
            Ingest.Described(
              title = MyLibrary.present[Source.Title](title.now()),
              authors = UploadForm.authors(authors.now()).flatMap(MyLibrary.present[Source.Author]),
              year = MyLibrary.present[Year](year.now()),
              doi = MyLibrary.present[Source.Doi](UploadForm.doi(doi.now())),
              provenance = None
            )
          )
        )
      )
      .`catch`[Unit](_ => preparing.set(UploadForm.State.Failed))

object UploadForm:
  enum State derives CanEqual:
    case Ready, Reading, Failed

  def uploading(share: Fetcher.Share): String = s"uploading ${share.percent}%"

  def waiting(listed: Worklist): Boolean = LibraryPage.written(listed.status) == "open"

  def kept(mine: String, previous: Option[String], suggested: Option[String], filled: Option[String]): String =
    filled.filter(_ => mine.trim.isEmpty || previous.contains(mine) || suggested.contains(mine)).getOrElse(mine)

  def authors(typed: String): Vector[String] = typed.split(';').toVector.map(_.trim).filter(_.nonEmpty)

  def doi(typed: String): String = typed.trim.replaceFirst("(?i)^https?://(dx\\.)?doi\\.org/", "")

  def size(bytes: Double): String =
    if bytes >= 1e6 then s"${(bytes / 1e5).round / 10.0} MB" else s"${(bytes / 1e3).round.max(1L)} kB"
