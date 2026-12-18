package com.histmersion
package operations.registry

import munit.FunSuite
import sttp.model.{Header, Method, QueryParams, Uri}
import sttp.shared.Identity
import sttp.tapir.{endpoint, extractFromRequest, stringBody, stringToPath, AttributeKey, AttributeMap}
import sttp.tapir.model.{ConnectionInfo, ServerRequest}
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.decodefailure.DefaultDecodeFailureHandler

final class InProcessSuite extends FunSuite:
  final private case class Posted(path: List[String], attributes: AttributeMap) extends ServerRequest:
    def protocol: String = "HTTP/1.1"
    def connectionInfo: ConnectionInfo = ConnectionInfo.NoInfo
    def underlying: Any = ()
    def pathSegments: List[String] = path
    def queryParameters: QueryParams = QueryParams()
    def method: Method = Method.POST
    def uri: Uri = Uri.unsafeParse(path.mkString("http://127.0.0.1:1/", "/", ""))
    def headers: Seq[Header] = Seq.empty
    def attribute[T](k: AttributeKey[T]): Option[T] = attributes.get(k)
    def attribute[T](k: AttributeKey[T], v: T): ServerRequest = Posted(path, attributes.put(k, v))
    def withUnderlying(underlying: Any): ServerRequest = this

  private val echo: ServerEndpoint[Any, Identity] =
    endpoint.post.in("echo").in(stringBody).out(stringBody).handleSuccess(text => s"[$text]")

  private def inner: InProcess = InProcess(Vector(echo), DefaultDecodeFailureHandler[Identity])

  private def nesting(body: Option[String]): ServerEndpoint[Any, Identity] =
    endpoint.post
      .in("outer")
      .in(extractFromRequest(identity))
      .out(stringBody)
      .handleSuccess { request =>
        val forwarded = request.withOverride(
          methodOverride = None,
          uriOverride = Some(Uri.unsafeParse("http://127.0.0.1:1/echo")),
          protocolOverride = None,
          connectionInfoOverride = None,
          pathSegmentsOverride = Some(List("echo")),
          queryParametersOverride = None,
          headersOverride = None
        )
        inner.answer(forwarded, body).body.getOrElse("-")
      }

  test("a call without a body reads none, not the body of the call that made it"):
    val outer = InProcess(Vector(nesting(None)), DefaultDecodeFailureHandler[Identity])
    assertEquals(outer.answer(Posted(List("outer"), AttributeMap.Empty), Some("the envelope")).body, Some("[]"))

  test("a call with a body reads its own"):
    val outer = InProcess(Vector(nesting(Some("the argument"))), DefaultDecodeFailureHandler[Identity])
    assertEquals(
      outer.answer(Posted(List("outer"), AttributeMap.Empty), Some("the envelope")).body,
      Some("[the argument]")
    )
