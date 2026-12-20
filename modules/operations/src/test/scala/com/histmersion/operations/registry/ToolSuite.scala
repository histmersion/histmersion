package com.histmersion
package operations.registry

import api.kernel.operation.{
  Asked,
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Rationale,
  Surface,
  Surfaces
}
import api.kernel.problem.Problem as WireProblem
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector

import io.circe.Json
import io.circe.parser.parse
import munit.FunSuite
import sttp.model.{Method, QueryParams, Uri}
import sttp.tapir.{path, query, stringBody, AttributeKey}
import sttp.tapir.model.{ConnectionInfo, ServerRequest}

final class ToolSuite extends FunSuite:
  private val catalogue = new Catalogue[Probe]:
    def operations: Vector[Catalogue.Declared[Probe, ?, ?]] =
      Vector(declare(Probe.Everywhere), declare(Probe.McpOnly))

    def operation[I, O](declared: Probe[I, O]): Operation[I, O] = declared match
      case Probe.Everywhere =>
        Operation(
          id = Operation.Id("everywhere"),
          summary = Operation.Summary("offered on every surface"),
          surfaces = Surfaces.Only(NonEmptyVector.one(Surface.Rest), Rationale("REST only")),
          exchange = Exchange.get(Input.empty.at("api", "everywhere"), Output.empty)
        )
      case Probe.McpOnly =>
        Operation(
          id = Operation.Id("mcp_only"),
          summary = Operation.Summary("offered to MCP only"),
          surfaces = Surfaces.Only(NonEmptyVector.one(Surface.Mcp), Rationale("a probe")),
          exchange = Exchange.get(
            Input
              .triple(
                Input.capture(path[String]("id").description("the item")).at("api", "items"),
                Input.query(query[Option[String]]("q").description("words")),
                Input.query(query[Int]("limit"))
              )
              .map(_ => ())(_ => ("", None, 0)),
            Output.empty
          )
        )

  private val registry = Registry(
    authentication = new Authentication:
      def principal(request: ServerRequest): Either[Problems, Principal] = Right(Principal.Anonymous)
      def reached(request: ServerRequest): Either[Problems, Unit] = Right(())
    ,
    authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.InstanceRead.name)),
    answers = new Answers:
      def wire(problem: Problem): WireProblem =
        WireProblem(WireProblem.Group("probe"), WireProblem.Case("probe"), WireProblem.Text("a probe"))
  )

  private def tool: Tool = registry.tools[Probe](catalogue, Tool.Rendering.json).head

  test("the serialized input schema preserves required fields and their descriptions"):
    val schema = parse(tool.inputSchema).fold(problem => fail(problem.message), identity)
    assertEquals(schema.hcursor.downField("required").as[Vector[String]], Right(Vector("id", "limit")))
    assertEquals(
      schema.hcursor.downField("properties").downField("id").downField("description").as[String],
      Right("the item")
    )
    assertEquals(schema.hcursor.downField("properties").downField("q").downField("type").as[String], Right("string"))

  private def original: ServerRequest = new ServerRequest:
    def protocol: String = "HTTP/1.1"
    def connectionInfo: ConnectionInfo = ConnectionInfo.NoInfo
    def underlying: Any = ()
    def pathSegments: List[String] = List("mcp")
    def queryParameters: QueryParams = QueryParams()
    def method: Method = Method.POST
    def uri: Uri = Uri.unsafeParse("http://127.0.0.1:1/mcp")
    def headers: Seq[sttp.model.Header] = Seq(sttp.model.Header("Authorization", "Bearer k"))
    def attribute[T](k: AttributeKey[T]): Option[T] = None
    def attribute[T](k: AttributeKey[T], v: T): ServerRequest = this
    def withUnderlying(underlying: Any): ServerRequest = this

  test("the tools are the operations that offer MCP, named by their ids"):
    assertEquals(registry.tools[Probe](catalogue, Tool.Rendering.json).map(_.name), Vector(Operation.Id("mcp_only")))

  test("a text-body tool forwards the literal document with its text content type"):
    val text = new Catalogue[Probe]:
      def operations: Vector[Catalogue.Declared[Probe, ?, ?]] = Vector(declare(Probe.Everywhere))
      def operation[I, O](declared: Probe[I, O]): Operation[I, O] = declared match
        case Probe.Everywhere =>
          Operation(
            Operation.Id("text"),
            Operation.Summary("read text"),
            Surfaces.All,
            Exchange.post(Input.body(stringBody).map(_ => ())(_ => "").at("api", "text"), Output.empty)
          )
        case Probe.McpOnly => catalogue.operation(declared)
    val document = "resolve: {}\ntexts:\n  O-one: |\n    ę😀\n"
    val forwarded = registry
      .tools[Probe](text, Tool.Rendering.json)
      .head
      .request(original, Json.obj("body" -> Json.fromString(document)))
      .fold(result => fail(result.toString), identity)
    assertEquals(forwarded.body, Some(document))
    assertEquals(forwarded.asked.body, Some(document))
    assertEquals(forwarded.request.header("Content-Type"), Some("text/plain"))

  test("a tool is described by its catalogue's guidance, else by its summary"):
    assertEquals(tool.description, "offered to MCP only")
    val guided = new Catalogue[Probe]:
      def operations: Vector[Catalogue.Declared[Probe, ?, ?]] = catalogue.operations
      def operation[I, O](declared: Probe[I, O]): Operation[I, O] = catalogue.operation(declared)
      override def guidance[I, O](declared: Probe[I, O]): Option[Operation.Guidance] =
        Some(Operation.Guidance("READ ONLY: a probe, at length"))
    assertEquals(
      registry.tools[Probe](guided, Tool.Rendering.json).map(_.description),
      Vector("READ ONLY: a probe, at length")
    )

  test("a tool's input lists the captures and query parameters, required unless optional"):
    val input = tool.input
    val properties = input.hcursor.downField("properties").keys.toVector.flatten
    val required = input.hcursor.downField("required").as[Vector[String]]
    assertEquals(properties, Vector("id", "q", "limit"))
    assertEquals(required, Right(Vector("id", "limit")))
    assertEquals(
      input.hcursor.downField("properties").downField("id").downField("description").as[String],
      Right("the item")
    )

  test("a call is the operation's request: its method, path and query, with the caller's headers"):
    val arguments = Json.obj("id" -> Json.fromString("a1"), "limit" -> Json.fromInt(5))
    tool.request(original, arguments) match
      case Right(forwarded) =>
        assertEquals(forwarded.request.method, Method.GET)
        assertEquals(forwarded.request.pathSegments, List("api", "items", "a1"))
        assertEquals(forwarded.request.queryParameters.toSeq, Seq("limit" -> "5"))
        assertEquals(forwarded.request.header("Authorization"), Some("Bearer k"))
        assertEquals(forwarded.body, None)
        assertEquals(forwarded.asked, Asked(Vector("a1"), Vector("limit" -> "5"), None))
        assertEquals(forwarded.asked.input(catalogue.operation(Probe.McpOnly)), Some(()))
      case Left(refused) => fail(refused.toString)

  test("an array argument is the query parameter repeated, one value each"):
    val arguments = Json.obj(
      "id" -> Json.fromString("a1"),
      "q" -> Json.arr(Json.fromString("walls"), Json.fromString("gate")),
      "limit" -> Json.fromInt(5)
    )
    tool.request(original, arguments) match
      case Right(forwarded) =>
        assertEquals(forwarded.request.queryParameters.getMulti("q"), Some(Seq("walls", "gate")))
        assertEquals(forwarded.request.queryParameters.getMulti("limit"), Some(Seq("5")))
      case Left(refused) => fail(refused.toString)

  test("a call without a capture is refused before it reaches the operation"):
    assertEquals(tool.request(original, Json.obj()), Left(Tool.Result.Refused("the argument id is missing")))

  test("declared tool aliases change the input schema and forward repeated values under the HTTP name"):
    val aliased = new Catalogue[Probe]:
      def operations: Vector[Catalogue.Declared[Probe, ?, ?]] = catalogue.operations
      def operation[I, O](declared: Probe[I, O]): Operation[I, O] = catalogue.operation(declared)
      override def toolArgument(parameter: Command.Parameter.Name): Command.Parameter.Name =
        if parameter == Command.Parameter.Name("q") then Command.Parameter.Name("words")
        else if parameter == Command.Parameter.Name("limit") then Command.Parameter.Name("take")
        else parameter
    val named = registry.tools[Probe](aliased, Tool.Rendering.json).head
    assertEquals(named.input.hcursor.downField("properties").keys.map(_.toVector), Some(Vector("id", "words", "take")))
    assertEquals(named.input.hcursor.downField("required").as[Vector[String]], Right(Vector("id", "take")))
    val arguments = Json.obj(
      "id" -> Json.fromString("a1"),
      "words" -> Json.arr(Json.fromString("wall"), Json.fromString("gate")),
      "take" -> Json.fromInt(5)
    )
    val request = named.request(original, arguments).fold(refused => fail(refused.toString), identity)
    assertEquals(request.request.queryParameters.getMulti("q"), Some(Seq("wall", "gate")))
    assertEquals(request.request.queryParameters.getMulti("limit"), Some(Seq("5")))
