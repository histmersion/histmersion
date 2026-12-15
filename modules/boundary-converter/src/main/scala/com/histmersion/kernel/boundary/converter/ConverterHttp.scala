package com.histmersion
package kernel.boundary.converter

import domain.kernel.capability.Io
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import kernel.Newtype
import util.http.{Client, Header, Http, Method, Request, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

final class ConverterHttp(http: Http, settings: Conversion.Settings, ids: IdSource) extends Io:
  import ConverterHttp.*

  def health: Either[Problems, Unit] =
    http
      .send(
        Request(
          Method.Get,
          endpoint("health"),
          Vector.empty,
          Vector.empty,
          None,
          Some(Client.Seconds(5L)),
          Client.Protocol.Http1
        )
      )
      .flatMap(accepted)
      .map(_ => ())

  def inspect(upload: Conversion.Upload): Either[Problems, Conversion.Inspection] =
    sent(upload, route = "inspect", timeout = Client.Seconds(60L)).flatMap { response =>
      try Right(readFromString[Protocol.Inspection](response.body.text).inspected)
      catch case _: JsonReaderException => unreadable(response)
    }

  def budget(count: Option[Conversion.Inspection], quality: Conversion.Quality): Client.Seconds =
    Conversion.Pages.scaled(count, quality, settings)

  def convert(upload: Conversion.Upload): Either[Problems, Conversion.Document] =
    val timeout = budget(inspect(upload).toOption, upload.quality)
    sent(upload, route = "convert", timeout = timeout).flatMap { response =>
      try Right(readFromString[Protocol.Document](response.body.text).document)
      catch case _: JsonReaderException => unreadable(response)
    }

  def thumbnail(
      upload: Conversion.Upload,
      pixels: Conversion.Pixels,
      timeout: Client.Seconds
  ): Either[Problems, Conversion.Thumbnail] =
    val boundary = Boundary.next(ids)
    http
      .send(
        Request(
          Method.Post,
          endpoint("thumbnail"),
          Vector(Header(Header.Name("Content-Type"), boundary.contentType)),
          Vector.empty,
          Some(multipart(upload, boundary, Vector("max_px" -> pixels.text))),
          Some(timeout),
          Client.Protocol.Http1
        )
      )
      .flatMap(accepted)
      .flatMap { response =>
        try Right(readFromString[Conversion.Thumbnail](response.body.text))
        catch case _: JsonReaderException => unreadable(response)
      }

  private def unreadable[A](response: Response): Either[Problems, A] =
    Left(NonEmptyVector.one(Conversion.Problem.Unreadable(settings.url, Conversion.Detail.of(response.body))))

  private def endpoint(route: String): Url = Address.endpoint(Address.lift.carried(settings.url), route)

  private def sent(upload: Conversion.Upload, route: String, timeout: Client.Seconds): Either[Problems, Response] =
    val boundary = Boundary.next(ids)
    http
      .send(
        Request(
          Method.Post,
          endpoint(route),
          Vector(
            Header(Header.Name("Content-Type"), boundary.contentType)
          ),
          Vector.empty,
          Some(multipart(upload, boundary)),
          Some(timeout),
          Client.Protocol.Http1
        )
      )
      .flatMap(accepted)

  private def accepted(response: Response): Either[Problems, Response] =
    if response.status.family == Status.Family.Success then Right(response)
    else
      Left(
        NonEmptyVector.one(
          Conversion.Problem.Refused(settings.url, response.status, Conversion.Detail.of(response.body))
        )
      )

  private def multipart(upload: Conversion.Upload, boundary: Boundary): Content =
    multipart(
      upload,
      boundary,
      Vector(
        "force_quality" -> (upload.quality == Conversion.Quality.High).toString,
        "dpi" -> settings.dpi.text,
        "max_image_px" -> settings.maxImage.text
      )
    )

  private def multipart(upload: Conversion.Upload, boundary: Boundary, fields: Vector[(String, String)]): Content =
    val marker = boundary.text
    val head =
      s"--$marker\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${upload.filename.safe}\"\r\nContent-Type: application/octet-stream\r\n\r\n"
    def field(name: String, value: String): String =
      s"--$marker\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
    val tail = "\r\n" + fields.map((name, value) => field(name = name, value = value)).mkString + s"--$marker--\r\n"
    Content.joined(Vector(Content.utf8(head), upload.content, Content.utf8(tail)))

object ConverterHttp:
  private type Boundary = Boundary.T
  private object Boundary extends Newtype[String, Pure]:
    def next(ids: IdSource): Boundary = carry(s"histmersion-${ids.next[Conversion.Upload]().toString}")
    extension (boundary: Boundary)
      def text: String = unwrap(boundary)
      def contentType: Header.Value =
        val header: Boundary = carry("multipart/form-data; boundary=" + unwrap(boundary))
        Header.Value.lift.carried(header)

  private type Address = Address.T
  private object Address extends Newtype[String, Pure]:
    def endpoint(base: Address, route: String): Url =
      val address: Address = carry(unwrap(base).trim.stripSuffix("/") + "/" + route)
      Url.lift.carried(address)
