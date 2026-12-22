package com.histmersion
package util.http

import kernel.{Newtype, Secret}
import util.storage.Content

import io.github.iltotore.iron.constraint.any.Pure

final case class Request(
    method: Method,
    url: Url,
    headers: Vector[Header],
    hidden: Vector[Header.Hidden],
    body: Option[Content],
    timeout: Option[Client.Seconds] = None,
    protocol: Client.Protocol = Client.Protocol.Automatic,
    parameters: Vector[Request.Parameter] = Vector.empty
)

object Request:
  def get(url: Url): Request = Request(Method.Get, url, Vector.empty, Vector.empty, None)

  final case class Parameter(name: Parameter.Name, value: Secret[Parameter.Value])

  object Parameter:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type Value = Value.T
    object Value extends Newtype[String, Pure]
