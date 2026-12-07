package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Address, Header, Http, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import scala.annotation.tailrec
import scala.caps.SharedCapability
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import scala.util.Try
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

final class HttpBasemapFetch(http: Http^, grants: Grants, largest: Response.Largest)
    extends Basemap.Fetch,
      SharedCapability:
  def transfer(
      source: BasemapService.LayerSource,
      store: BasemapStore^,
      dryRun: Basemap.DryRun,
      cancellation: Basemap.Cancellation^
  ): Either[Problems, Basemap.LayerFetch] =
    resolved(source).flatMap { chosen =>
      ranged(chosen, start = 0L, length = 127L, expected = None, cancellation = cancellation).flatMap { first =>
        val reader = new PmTiles.Reader:
          def read(offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[PmTiles.Problem, Vector[Byte]] =
            ranged(
              chosen,
              start = PmTiles.ByteOffset.rawOf(offset),
              length = PmTiles.ByteCount.rawOf(count),
              expected = Some(first),
              cancellation = cancellation
            )
              .map(_.bytes)
              .left
              .map(problems => PmTiles.Problem.Read(PmTiles.Damage.lifted(problems.head.toString)))
        val planned = for
          index <- PmTiles.Index.open(reader)
          entries <- index.entries(reader, chosen.maximum.getOrElse(index.header.maxZoom))
          metadata <-
            if PmTiles.ByteCount.rawOf(index.header.metadataLength) == 0L then Right(Vector.empty[Byte])
            else reader.read(index.header.metadataOffset, index.header.metadataLength)
        yield (index, entries, metadata)
        planned.left.map(NonEmptyVector.one(_)).flatMap { (index, entries, metadata) =>
          PmTilesExtract
            .plan(
              index,
              entries,
              metadata,
              chosen.bbox,
              chosen.maximum.getOrElse(index.header.maxZoom),
              PmTiles.ByteCount.lift.carried(largest)
            )
            .flatMap { plan =>
              dryRun match
                case Basemap.DryRun.DryRun =>
                  Right(
                    Basemap.LayerFetch(
                      chosen.layer,
                      Basemap.LayerFetch.Bytes.lift.carried(plan.bytes),
                      None,
                      Basemap.LayerFetch.Written.lifted(raw = false)
                    )
                  )
                case Basemap.DryRun.Apply =>
                  val digest = MessageDigest.getInstance("SHA-256")
                  plan.prefix.foreach(byte => digest.update(byte))
                  val cursor = AtomicInteger(0)
                  val parts = new BasemapStore.Parts:
                    def next(): Either[Problems, Option[Vector[Byte]]] =
                      val position = cursor.getAndIncrement()
                      if position >= plan.chunks.size then Right(None)
                      else
                        val chunk = plan.chunks(position)
                        ranged(
                          chosen,
                          start =
                            PmTiles.ByteOffset.rawOf(index.header.dataOffset) + PmTiles.ByteOffset.rawOf(chunk.offset),
                          length = PmTiles.ByteCount.rawOf(chunk.count),
                          expected = Some(first),
                          cancellation = cancellation
                        ).map { answer =>
                          answer.bytes.foreach(byte => digest.update(byte))
                          Some(answer.bytes)
                        }
                  store.writeParts(chosen.layer, plan.prefix, parts).map { _ =>
                    Basemap.LayerFetch(
                      chosen.layer,
                      Basemap.LayerFetch.Bytes.lift.carried(plan.bytes),
                      Some(Basemap.Text.lifted(digest.digest().map(byte => f"${byte & 0xff}%02x").mkString)),
                      Basemap.LayerFetch.Written.lifted(raw = true)
                    )
                  }
            }
        }
      }
    }

  final private case class RangeAnswer(bytes: Vector[Byte], total: Long, etag: Header.Value)

  private def ranged(
      source: BasemapService.LayerSource,
      start: Long,
      length: Long,
      expected: Option[RangeAnswer],
      cancellation: Basemap.Cancellation^
  ): Either[Problems, RangeAnswer] =
    val end = start + length - 1L
    val headers = Vector(
      Header(
        Header.Name("Range"),
        Header.Value.lift.carried(Basemap.Text.lifted(s"bytes=${start.toString}-${end.toString}"))
      )
    ) ++ expected.map(answer => Header(Header.Name("If-Match"), answer.etag))
    if cancellation.state == Basemap.Cancellation.State.Cancelled then
      Left(NonEmptyVector.one(Basemap.Problem.Cancelled(source.layer.wire)))
    else
      followed(source, source.url, 0, headers).flatMap { response =>
        val contentRange =
          response
            .header(Header.Name("Content-Range"))
            .map(value => Basemap.Text.rawOf(Basemap.Text.lift.carried(value)))
        val total = contentRange.flatMap(_.split('/').lastOption).flatMap(_.toLongOption)
        val etag = response.header(Header.Name("ETag"))
        (total, etag) match
          case (Some(size), Some(tag))
              if response.status == Status(206) && size > end && contentRange.contains(
                s"bytes ${start.toString}-${end.toString}/${size.toString}"
              ) && response.body.size == length && expected
                .forall(answer => answer.total == size && answer.etag == tag) =>
            Right(RangeAnswer(response.body.toBytes.toVector, size, tag))
          case _ => failed(source, source.url, "the range answer has the wrong length, range or archive version")
      }

  private def resolved(source: BasemapService.LayerSource): Either[Problems, BasemapService.LayerSource] =
    source.listing match
      case None          => Right(source)
      case Some(listing) =>
        followed(source, listing.url, 0).flatMap { answer =>
          if answer.status.family != Status.Family.Success then failed(source, listing.url, "the build listing failed")
          else
            val builds = Try(readFromString[Json](answer.body.text)).toOption
              .flatMap(_.asArray)
              .toVector
              .flatten
              .flatMap(_.asObject.flatMap(_("key")).flatMap(_.asString))
              .filter(_.endsWith(".pmtiles"))
              .sorted
            val asked = Basemap.Text.rawOf(listing.build).trim
            val chosen: Option[String] =
              if asked.isEmpty || asked.equalsIgnoreCase("latest") then builds.lastOption else Some(asked)
            chosen match
              case None        => failed(source, listing.url, "the build listing contains no PMTiles build")
              case Some(build) =>
                Right(
                  source
                    .modify(_.url)
                    .setTo(
                      Url.lift.carried(
                        Basemap.Text
                          .lifted(Basemap.Text.rawOf(Basemap.Text.lift.carried(source.url)).replace("{build}", build))
                      )
                    )
                )
        }

  @tailrec private def followed(
      source: BasemapService.LayerSource,
      url: Url,
      hops: Int,
      headers: Vector[Header] = Vector.empty
  ): Either[Problems, Response] =
    admitted(source, url) match
      case Left(problems) => Left(problems)
      case Right(at)      =>
        http.download(Request.get(url).modify(_.headers).setTo(headers), at, largest) match
          case Left(problems)  => Left(problems)
          case Right(response) =>
            response.redirect(url) match
              case Some(_) if hops >= 5 => failed(source, url, "the redirect chain is too long")
              case Some(next)           => followed(source, next, hops + 1, headers)
              case None                 => Right(response)

  private def admitted(source: BasemapService.LayerSource, url: Url): Either[Problems, Address] =
    if grants.reaches(url) != Url.Coverage.Within || url.transport != Some(Url.Transport.Https) then
      refused(source, url)
    else
      url.host match
        case None       => refused(source, url)
        case Some(host) =>
          http.addresses(host).flatMap {
            case first +: others if (first +: others).forall(_.reach == Address.Reach.Public) => Right(first)
            case _                                                                            => refused(source, url)
          }

  private def refused[A](source: BasemapService.LayerSource, url: Url): Either[Problems, A] =
    Left(
      NonEmptyVector.one(
        Basemap.Problem.FetchRefused(url, Basemap.Text.lifted(Basemap.Layer.File.rawOf(source.layer.file)))
      )
    )

  private def failed[A](source: BasemapService.LayerSource, url: Url, damage: String): Either[Problems, A] =
    Left(
      NonEmptyVector.one(
        Basemap.Problem.FetchFailed(
          url,
          at = Basemap.Text.lifted(Basemap.Layer.File.rawOf(source.layer.file)),
          damage = Basemap.Text.lifted(damage)
        )
      )
    )
