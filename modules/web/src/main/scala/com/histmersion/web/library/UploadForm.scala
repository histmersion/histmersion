package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.library.ingest.{Ingest, IngestOperations}
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{File, HTMLInputElement}

import java.nio.ByteBuffer

import scala.scalajs.js.typedarray.Int8Array

final class UploadForm(allowed: Allowed[Permission.LibraryWrite], transport: Fetcher):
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
  private val key: Var[Option[Citekey]] = Var(None)
  private val quality: Var[Option[Ingest.Quality]] = Var(None)
  private val force: Var[Option[Ingest.Force]] = Var(None)
  private val preparing: Var[UploadForm.State] = Var(UploadForm.State.Ready)

  def element: HtmlElement = form(
    Classes.of(Class.LibraryEditor),
    h2("Upload a file"),
    label(
      "File",
      input(
        Classes.of(Class.Field),
        typ := "file",
        onChange --> { event =>
          event.target match
            case input: HTMLInputElement => file.set(Option(input.files).flatMap(files => Option(files.item(0))))
            case _                       => ()
        }
      )
    ),
    label(
      "Citekey",
      input(Classes.of(Class.Field), onInput.mapToValue --> (raw => key.set(MyLibrary.present[Citekey](raw))))
    ),
    label(
      input(
        typ := "checkbox",
        onChange.mapToChecked --> (checked => force.set(summon[DomValue[Ingest.Force]].read(checked.toString).toOption))
      ),
      "Replace a stored original"
    ),
    label(
      input(
        typ := "checkbox",
        onChange.mapToChecked --> (checked =>
          quality.set(summon[DomValue[Ingest.Quality]].read(checked.toString).toOption)
        )
      ),
      "Use the slow, careful OCR"
    ),
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      child.text <-- request.state.map(
        Sidebar.line[Ingest.Accepted](accepted =>
          s"Queued ${LibraryPage.written(accepted.citekey)} · ${LibraryPage.written(accepted.jobId)}"
        )
      )
    ),
    p(
      Classes.of(Class.Status),
      child.text <-- preparing.signal.map {
        case UploadForm.State.Ready   => ""
        case UploadForm.State.Reading => "Reading the file…"
        case UploadForm.State.Failed  => "The file could not be read. Choose it again."
      }
    ),
    button(
      Classes.of(Class.Btn),
      typ := "submit",
      "Upload",
      disabled <-- file.signal
        .combineWith(preparing.signal, request.state)
        .map((selected, state, sent) => selected.isEmpty || state == UploadForm.State.Reading || Sidebar.busy(sent))
    ),
    onSubmit.preventDefault --> (_ => file.now().foreach(send))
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
        preparing.set(UploadForm.State.Ready)
        request.run(
          (
            (
              key.now(),
              name,
              quality.now(),
              force.now(),
              None,
              Vector(Ingest.Part(Ingest.Part.Name("file"), bytes, name))
            ),
            UploadForm.undescribed
          )
        )
      )
      .`catch`[Unit](_ => preparing.set(UploadForm.State.Failed))

object UploadForm:
  def undescribed: Ingest.Described =
    Ingest.Described(title = None, authors = Vector.empty, year = None, doi = None, provenance = None)

  enum State derives CanEqual:
    case Ready, Reading, Failed
