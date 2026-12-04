package com.histmersion.util.http

import com.histmersion.util.storage.Content

final case class Response(status: Status, headers: Vector[Header], body: Content):
  def header(name: Header.Name): Option[Header.Value] =
    headers.collectFirst { case Header(found, value) if found.sameAs(name) == Header.Match.Same => value }
