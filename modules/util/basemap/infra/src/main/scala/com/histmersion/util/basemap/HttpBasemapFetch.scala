package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Request, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import scala.caps.SharedCapability

final class HttpBasemapFetch(http: Http^, grants: Grants) extends Basemap.Fetch, SharedCapability:
  def fetch(source: BasemapService.LayerSource): Either[Problems, Vector[Byte]] =
    val url = source.url
    val at = Basemap.Text.lifted(Basemap.Layer.File.rawOf(source.layer.file))
    if grants.reaches(url) != Url.Coverage.Within then
      Left(NonEmptyVector.one(Basemap.Problem.FetchRefused(url = url, at = at)))
    else
      http.send(Request.get(url)).flatMap { response =>
        response.status.family match
          case Status.Family.Success => Right(response.body.toBytes.toVector)
          case _                     =>
            Left(
              NonEmptyVector.one(
                Basemap.Problem.FetchFailed(
                  url = url,
                  at = at,
                  damage = Basemap.Text.lifted(s"HTTP ${response.status.family.productPrefix}")
                )
              )
            )
      }
