package com.histmersion.upstreams.pmc

import com.histmersion.plugin.api.{Http, Plugin}
import java.security.MessageDigest
import java.util.HexFormat

final class PmcDataset(base: PmcDataset.Base, http: Http):
  def record(pmcid: Record.Pmcid): Either[Plugin.Failure, Option[Record]] =
    if !pmcid.wellFormed then Right(None)
    else
      http
        .get(Http.Url.of(s"${base.root}/?list-type=2&prefix=metadata/${pmcid.plain}."), Vector.empty)
        .map(listing => Record.latest(pmcid, listing.body))
        .flatMap {
          case None          => Right(None)
          case Some(version) =>
            http
              .get(Http.Url.of(s"${base.root}/metadata/${pmcid.plain}.${version.plain.toString}.json"), Vector.empty)
              .flatMap(answer => Record.read(answer.body))
        }

  def download(copy: Record.Copy): Either[Plugin.Failure, PmcDataset.Download] =
    val url = Http.Url.of(s"${base.root}/${copy.key.plain}")
    http.get(url, Vector.empty).flatMap { answer =>
      if copy.md5.exists(_ != PmcDataset.md5(answer.body)) then
        Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
      else Right(PmcDataset.Download(url, answer.body))
    }

object PmcDataset:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[PmcDataset] def root: String = base.plain.stripSuffix("/")

  final case class Download(url: Http.Url, body: Http.Answer.Body)

  private def md5(body: Http.Answer.Body): Record.Copy.Md5 =
    Record.Copy.Md5.of(HexFormat.of.formatHex(MessageDigest.getInstance("MD5").digest(Array.from(body.plain))))
