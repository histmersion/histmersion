package com.histmersion.util.http

import com.histmersion.util.storage.Content

final case class Request(method: Method, url: Url, headers: Vector[Header], body: Option[Content])

object Request:
  def get(url: Url): Request = Request(Method.Get, url, Vector.empty, None)
