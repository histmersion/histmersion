package com.histmersion.plugin.testkit.recorded

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.http.{Header, Method, Status, Url}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class Exchange(verb: Exchange.Verb, url: Url, status: Option[Status], headers: Vector[Exchange.Kept])
    derives KindlingsJsonValueCodec

object Exchange:
  final case class Kept(name: Header.Name, value: Header.Value) derives CanEqual

  type Verb = Verb.T
  object Verb extends Newtype[String, Pure]:
    def of(method: Method): Verb = method match
      case Method.Get    => Verb("GET")
      case Method.Head   => Verb("HEAD")
      case Method.Post   => Verb("POST")
      case Method.Put    => Verb("PUT")
      case Method.Patch  => Verb("PATCH")
      case Method.Delete => Verb("DELETE")
