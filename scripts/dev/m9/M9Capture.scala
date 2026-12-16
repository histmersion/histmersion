package com.histmersion
package server.agents

import domain.automation.agents.{LlmCall, SttpAiJson}
import util.json.RawJson
import util.json.RawJson.noSpaces

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec.derived
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import sttp.ai.core.agent.{AgentFailure, AgentResponse, AgentResult}
import sttp.ai.core.agent.testing.RecordedRequest

import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, StandardOpenOption}
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import javax.sql.DataSource

import scala.collection.concurrent.TrieMap
import scala.jdk.CollectionConverters.*

object M9Capture:
  private val sequence = AtomicLong()
  private val context = InheritableThreadLocal[(String, String)]()
  private val directory = Path.of(sys.env("HISTMERSION_M9_CAPTURE_DIR"))
  private val roots = TrieMap.empty[Path, (String, String)]
  private val runToken = "hmrt_[0-9a-fA-F]+".r
  private val credential =
    "(?i)((?:[a-z_]*(?:token|secret|password)|(?:api|secret|access)[_-]?key|authorization)[\\\\\"]*\\s*[:=]\\s*[\\\\\"]*)([^\\s\\\"\\\\,}]+)".r
  private val bearer = "(?i)Bearer\\s+(?!REDACTED\\b)[a-z0-9._~+/-]+".r
  private val providerKey = "\\bsk-[a-zA-Z0-9_-]+".r

  def redact(value: String): String =
    val runs = runToken.replaceAllIn(value, "REDACTED")
    val headers = bearer.replaceAllIn(runs, "REDACTED")
    val fields = credential.replaceAllIn(headers, matched => matched.group(1) + "REDACTED")
    providerKey.replaceAllIn(fields, "REDACTED")

  private def secretKey(key: String): Boolean =
    val normalized = key.toLowerCase(java.util.Locale.ROOT).replaceAll("[-_]", "")
    Set("key", "apikey", "xapikey", "authorization", "password", "secret").contains(normalized) ||
    normalized.endsWith("apikey") || normalized.endsWith("secretkey") || normalized.endsWith("accesskey") ||
    normalized.endsWith("token") || normalized.endsWith("tokenhash") ||
    normalized.endsWith("secret") || normalized.endsWith("password")

  def redactJson(value: Json): Json = value match
    case Json.Str(text)                                                                 => Json.fromString(redact(text))
    case Json.Arr(values) if values.size == 2 && values.head.asString.exists(secretKey) =>
      Json.arr(values.head, Json.fromString("REDACTED"))
    case Json.Arr(values) => Json.fromValues(values.map(redactJson))
    case Json.Obj(fields) =>
      Json.fromJsonObject(JsonObject.fromIterable(fields.fields.map { (key, entry) =>
        key -> (if secretKey(key) then Json.fromString("REDACTED") else redactJson(entry))
      }))
    case other => other

  def safe(value: String): String =
    require(redact(value) == value, "refusing to write a capture credential")
    value

  def guard(url: String): Unit =
    require(url.matches("jdbc:postgresql://127\\.0\\.0\\.1:55473/[a-z0-9_]+_test"), "unsafe M9 capture database")

  def metadataTarget(url: String): String =
    val uri = URI.create(url.stripPrefix("jdbc:"))
    require(
      uri.getScheme == "postgresql" && uri.getHost == "127.0.0.1" && uri.getPort == 55473 &&
        uri.getPath.matches("/[a-z0-9_]+_test") && Option(uri.getUserInfo).isEmpty && Option(uri.getFragment).isEmpty,
      "unsafe M9 capture connection"
    )
    uri.getPath.drop(1)

  private def hash(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map(byte => f"${byte & 0xff}%02x").mkString

  private def artifact(value: String): Json =
    val bytes = safe(redact(value)).getBytes(UTF_8)
    val digest = hash(bytes)
    val destination = directory.resolve(s"$digest.json")
    val _ = Files.write(destination, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
    Json.obj("sha256" -> Json.fromString(digest), "bytes" -> Json.fromInt(bytes.length))

  private def json[A: JsonValueCodec](input: A): Json =
    RawJson.parse(writeToString(input)).fold(error => throw IllegalStateException(error.toString), identity)

  private def bytes(input: Array[Byte]): Json =
    val text = UTF_8.newDecoder().decode(ByteBuffer.wrap(input)).toString
    val clean = safe(redact(text)).getBytes(UTF_8)
    Json.obj("base64" -> Json.fromString(java.util.Base64.getEncoder.encodeToString(clean)))

  def model[Out](call: LlmCall[Out]): Unit =
    event(
      "model-request",
      Json.obj(
        "system" -> Json.fromString(call.system.value),
        "user" -> Json.fromString(call.user.value),
        "schema" -> SttpAiJson.answerSchema(call.schema),
        "maxTokens" -> Json.fromInt(call.maxTokens.value),
        "maxIterations" -> Json.fromInt(call.maxIterations.value),
        "scope" -> Json.fromString(call.scope.toString),
        "tools" -> Json.fromValues(
          call.tools.map(tool =>
            Json.obj(
              "name" -> Json.fromString(tool.name),
              "description" -> Json.fromString(tool.description),
              "schema" -> SttpAiJson.inputSchema(tool)
            )
          )
        )
      )
    )

  def script(responses: Seq[AgentResponse]): Unit = event("model-script", json(responses))

  def traffic(requests: Seq[RecordedRequest]): Unit =
    event(
      "model-traffic",
      Json.fromValues(
        requests.map(request =>
          Json.obj(
            "history" -> json(request.history),
            "includeTools" -> Json.fromBoolean(request.includeTools),
            "system" -> request.systemPrompt.fold(Json.Null)(Json.fromString),
            "schema" -> request.responseSchema.fold(Json.Null)(SttpAiJson.answerSchema),
            "tools" -> Json.fromValues(
              request.toolsOffered.map(tool =>
                Json.obj(
                  "name" -> Json.fromString(tool.name),
                  "description" -> Json.fromString(tool.description),
                  "schema" -> RawJson
                    .parse(tool.schema.noSpaces)
                    .fold(error => throw IllegalStateException(error.toString), identity)
                )
              )
            ),
            "iteration" -> json(request.iterationInfo)
          )
        )
      )
    )

  def result[Out](call: LlmCall[Out], result: AgentResult[Either[AgentFailure, Out]]): Unit =
    event(
      "model-result",
      Json.obj(
        "answer" -> result.finalAnswer.fold(
          failure => Json.obj("failure" -> Json.fromString(failure.toString)),
          SttpAiJson.encoded(call.schema, _)
        ),
        "usage" -> json(result.usage),
        "calls" -> json(result.llmCalls),
        "tools" -> json(result.toolCalls),
        "history" -> json(result.history),
        "finish" -> Json.fromString(result.finishReason.toString)
      )
    )

  def operation(method: String, path: String, body: String, status: Int, response: String): Unit =
    event(
      "operation",
      Json.obj(
        "method" -> Json.fromString(method),
        "path" -> Json.fromString(path),
        "body" -> Json.fromString(body),
        "status" -> Json.fromInt(status),
        "response" -> Json.fromString(response)
      )
    )

  def event(kind: String, input: String): Unit = event(kind, Json.fromString(input))

  def recorder(kind: String): Json => Unit =
    val site = Option(context.get())
    input =>
      site.foreach { owner =>
        val previous = context.get()
        context.set(owner)
        try event(kind, input)
        finally context.set(previous)
      }

  def event(kind: String, input: Json): Unit =
    Option(context.get()).foreach { (suite, test) =>
      val index = sequence.getAndIncrement()
      val record = Json.obj(
        "suite" -> Json.fromString(suite),
        "test" -> Json.fromString(test),
        "index" -> Json.fromLong(index),
        "kind" -> Json.fromString(kind),
        "body" -> artifact(redactJson(input).noSpaces)
      )
      val _ = Files.writeString(directory.resolve(f"event-$index%08d.json"), record.noSpaces, UTF_8)
    }

  private def snapshot(ds: DataSource): Json =
    val connection = ds.getConnection
    try
      val url = connection.getMetaData.getURL
      val database = metadataTarget(url)
      val connectionCheck = connection.createStatement()
      try
        val result = connectionCheck.executeQuery("SELECT current_database()")
        require(
          result.next() && result.getString(1) == database,
          "M9 capture database does not match the guarded connection target"
        )
      finally connectionCheck.close()
      event("database", database)
      connection.setAutoCommit(false)
      connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ)
      val tables = connection.createStatement()
      try
        val result =
          tables.executeQuery("SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename")
        val captured = Vector.newBuilder[(String, Json)]
        while result.next() do
          val table = result.getString(1)
          require(table.matches("[a-z_0-9]+"), "unsafe table name")
          val statement = connection.createStatement()
          try
            val rows = statement.executeQuery(
              s"SELECT to_jsonb(t)::text FROM public.\"$table\" t ORDER BY to_jsonb(t)::text COLLATE \"C\""
            )
            val values = Vector.newBuilder[Json]
            while rows.next() do
              values += RawJson
                .parse(rows.getString(1))
                .fold(error => throw IllegalStateException(error.toString), identity)
            captured += table -> Json.fromValues(values.result())
          finally statement.close()
        Json.fromJsonObject(JsonObject.fromIterable(captured.result()))
      finally tables.close()
    finally connection.close()

  def begin(suite: String, test: String, ds: DataSource): Unit =
    beginTest(suite, test)
    event("before", snapshot(ds))

  def checkpoint(kind: String, ds: DataSource): Unit = event(kind, snapshot(ds))

  def end(suite: String, test: String, ds: DataSource, block: String): Unit =
    context.set(suite -> test)
    event("after", snapshot(ds))
    event("transcript", block)
    endTest()

  def beginTest(suite: String, test: String): Unit =
    Files.createDirectories(directory)
    context.set(suite -> test)

  def fake(root: Path): Unit =
    Option(context.get()).foreach { site =>
      roots.put(root, site)
      event("process-fixture", root.toString)
    }

  def tree(root: Path): Unit =
    val walk = Files.walk(root)
    try
      val files = walk.iterator().asScala.toVector.filter(Files.isRegularFile(_)).sortBy(_.toString).map { path =>
        Json.obj(
          "path" -> Json.fromString(root.relativize(path).toString),
          "bytes" -> bytes(Files.readAllBytes(path))
        )
      }
      event("files", Json.obj("root" -> Json.fromString(root.toString), "files" -> Json.fromValues(files)))
    finally walk.close()

  def endTest(): Unit =
    Option(context.get()).foreach { site =>
      roots.iterator.filter((_, owner) => owner == site).foreach { (root, _) =>
        tree(root)
        roots.remove(root)
      }
    }
    context.remove()

  def answer(suite: String, name: String, actual: String): Unit =
    Files.createDirectories(directory)
    context.set(suite -> name)
    event("answer", actual)
    context.remove()

trait M9Fixture extends munit.FunSuite:
  override def beforeEach(context: BeforeEach): Unit =
    super.beforeEach(context)
    M9Capture.beginTest(getClass.getSimpleName, context.test.name)

  override def afterEach(context: AfterEach): Unit =
    try M9Capture.endTest()
    finally super.afterEach(context)
