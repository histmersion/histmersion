package com.histmersion.server

import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.operations.registry.Authentication
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.Access
import sttp.model.{HeaderNames, Method}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.model.ServerRequest

final class ServerAuthentication(access: Access) extends Authentication:
  def principal(request: ServerRequest): Either[Problems, Principal] =
    val remote = request.connectionInfo.remote
      .map(socket => socket.getAddress.getHostAddress.takeWhile(_ != '%'))
      .flatMap(ServerAuthentication.written)
      .flatMap(_.address)
    remote
      .toRight(NonEmptyVector.one(Access.Problem.RefusedNetwork))
      .flatMap { address =>
        access
          .admit(
            Access.Request(
              address,
              host = request.header(HeaderNames.Host).flatMap(ServerAuthentication.written),
              origin = request.header(HeaderNames.Origin).flatMap(ServerAuthentication.written),
              bearer = request
                .header(HeaderNames.Authorization)
                .filter(_.startsWith("Bearer "))
                .flatMap(header => ServerAuthentication.written(header.stripPrefix("Bearer ").trim)),
              change = if request.method.is(Method.GET) || request.method.is(Method.HEAD) then Access.Change.Reads
              else Access.Change.Writes
            )
          )
          .left
          .map(NonEmptyVector.one)
          .map(_ => Principal.Local)
      }

object ServerAuthentication:
  private def written(text: String): Option[Access.Written] =
    summon[Codec[String, Access.Written, CodecFormat.TextPlain]].decode(text) match
      case DecodeResult.Value(found) => Some(found)
      case _                         => None
