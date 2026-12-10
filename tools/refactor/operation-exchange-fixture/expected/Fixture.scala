package com.histmersion.api.kernel.operation

object Fixture:
  final case class Segment(text: String):
    def /(other: Segment): Segment = Segment(text + "/" + other.text)
    def /(other: String): Segment = Segment(text + "/" + other)

  extension (text: String)
    def /(other: String): Segment = Segment(text + "/" + other)
    def /(other: Segment): Segment = Segment(text + "/" + other.text)

  final case class Query(name: String):
    def description(text: String): Query = this
    def default(value: Any): Query = this

  final case class Body(name: String)
  def path[A](name: String): Segment = Segment(name)
  def query[A](name: String): Query = Query(name)
  def kindQuery: Query = Query("kind")
  def header[A](name: String): Body = Body(name)
  def stringBody: Body = Body("text")
  def text: Body = Body("markdown")
  def byteArrayBody: Body = Body("bytes")
  def statusCode: Body = Body("status")

  final case class Endpoint(inputs: Vector[Any], outputs: Vector[Any]):
    def in(input: Any): Endpoint = Endpoint(inputs :+ input, outputs)
    def out(output: Any): Endpoint = Endpoint(inputs, outputs :+ output)
    def get: Endpoint = this
    def post: Endpoint = this
    def put: Endpoint = this
    def patch: Endpoint = this
    def delete: Endpoint = this

  final case class Input(parts: Vector[Any]):
    def at(segments: String*): Input = this
    def followedBy(segments: String*): Input = this

  object Input:
    def empty: Input = Input(Vector.empty)
    def capture(value: Any): Input = Input(Vector(value))
    def query(value: Any): Input = Input(Vector(value))
    def body(value: Any): Input = Input(Vector(value))
    def pair(a: Input, b: Input): Input = Input(a.parts ++ b.parts)
    def triple(a: Input, b: Input, c: Input): Input = Input(a.parts ++ b.parts ++ c.parts)
    def quadruple(a: Input, b: Input, c: Input, d: Input): Input = Input(a.parts ++ b.parts ++ c.parts ++ d.parts)
    def quintuple(a: Input, b: Input, c: Input, d: Input, e: Input): Input = Input(
      a.parts ++ b.parts ++ c.parts ++ d.parts ++ e.parts
    )
    def sextuple(a: Input, b: Input, c: Input, d: Input, e: Input, f: Input): Input = Input(
      a.parts ++ b.parts ++ c.parts ++ d.parts ++ e.parts ++ f.parts
    )

  final case class Output(parts: Vector[Any])
  object Output:
    def empty: Output = Output(Vector.empty)
    def bytes: Output = Output(Vector(byteArrayBody))
    def status: Output = Output(Vector(statusCode))
    def body(value: Any): Output = Output(Vector(value))
    def header(value: Any): Output = Output(Vector(value))
    def quintuple(a: Output, b: Output, c: Output, d: Output, e: Output): Output = Output(
      a.parts ++ b.parts ++ c.parts ++ d.parts ++ e.parts
    )

  final case class Exchange(input: Input, output: Output)
  object Exchange:
    def get(input: Input, output: Output): Exchange = Exchange(input, output)
    def post(input: Input, output: Output): Exchange = Exchange(input, output)
    def put(input: Input, output: Output): Exchange = Exchange(input, output)
    def patch(input: Input, output: Output): Exchange = Exchange(input, output)
    def delete(input: Input, output: Output): Exchange = Exchange(input, output)

  final case class Operation(id: String, summary: String, surfaces: Int, exchange: Exchange)
  object Operation:
    def answering: Endpoint = Endpoint(Vector.empty, Vector.empty)
    def json[A]: Body = Body("json")
    def apply(id: String, summary: String, surfaces: Int, endpoint: Endpoint): Operation =
      Operation(id, summary, surfaces, Exchange(Input(endpoint.inputs), Output(endpoint.outputs)))
