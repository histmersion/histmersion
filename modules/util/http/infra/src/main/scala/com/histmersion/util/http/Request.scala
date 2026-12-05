package com.histmersion.util.http

import com.histmersion.util.storage.Content

final case class Request(
    method: Method,
    url: Url,
    headers: Vector[Header],
    hidden: Vector[Header.Hidden],
    body: Option[Content]
)

object Request:
  def get(url: Url): Request = Request(Method.Get, url, Vector.empty, Vector.empty, None)
