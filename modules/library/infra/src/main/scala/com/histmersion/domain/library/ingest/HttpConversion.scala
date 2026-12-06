package com.histmersion.domain.library.ingest

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.domain.library.sources.Body
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.converter.{Conversion, ConverterHttp}
import com.histmersion.util.http.{Client, Http, Url}
import com.histmersion.util.storage.Content
import io.github.iltotore.iron.constraint.any.Pure
import scala.collection.immutable.ArraySeq

final class HttpConversion(http: Http, settings: Converter.Settings, ids: IdSource) extends Converter:
  private val client: ConverterHttp = ConverterHttp(
    http,
    Conversion.Settings(
      Url.lift.carried(settings.url),
      Client.Seconds.lift.rewrapped(settings.timeoutSeconds),
      Conversion.Seconds.lift.carried(settings.secondsPerPage),
      Conversion.Seconds.lift.carried(settings.secondsPerPageQuality),
      Conversion.Seconds.lift.carried(settings.secondsPerScannedPage),
      Conversion.Dpi.lift.rewrapped(settings.dpi),
      Conversion.Pixels.lift.rewrapped(settings.maxImagePx)
    ),
    ids
  )

  def health: Either[Problems, Unit] = client.health

  def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
    val bytes: HttpConversion.Bytes = HttpConversion.Bytes.lift.carried(original.bytes)
    client
      .convert(
        Conversion.Upload(
          Conversion.Filename.lift.carried(original.name),
          bytes.content,
          quality match
            case Converter.Quality.Fast => Conversion.Quality.Fast
            case Converter.Quality.High => Conversion.Quality.High
        )
      )
      .map(document =>
        Converter.Document(
          Body.Text.lift.carried(document.markdown),
          Converter.Pages.lift.carried(document.pages),
          HttpConversion.Count.images(document.images)
        )
      )

object HttpConversion:
  private type Bytes = Bytes.T
  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    extension (bytes: Bytes) def content: Content = Content.of(IArray.unsafeFromArray(unwrap(bytes).toArray))

  private object Count extends Newtype[Int, Pure]:
    def images(images: Vector[Conversion.Image]): Converter.Images =
      val count: T = carry(images.size)
      Converter.Images.lift.carried(count)
