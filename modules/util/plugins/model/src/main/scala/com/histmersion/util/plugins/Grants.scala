package com.histmersion.util.plugins

import com.histmersion.util.http.Url

final case class Grants(hosts: Vector[Url.Host]):
  def reaches(url: Url): Url.Coverage =
    url.host match
      case Some(host) if hosts.exists(host.within(_) == Url.Coverage.Within) => Url.Coverage.Within
      case Some(_) | None                                                    => Url.Coverage.Outside

object Grants:
  def none: Grants = Grants(Vector.empty)
