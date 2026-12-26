package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiHttp, AiStop, AiTool, AiTurn, AiUsage, Http}

import munit.FunSuite

final class AnswerReadingSuite extends FunSuite:
  private val url = Http.Url("http://127.0.0.1:1/v1")

  private def answered(status: Int, body: String): AiHttp.Answer =
    AiHttp.Answer(AiHttp.Answer.Status.of(status), Map.empty, AiHttp.Body.of(body))

  private def usage(input: Long, output: Long, read: Long, written: Long, reasoning: Long): Option[AiUsage] =
    Some(spent(input = input, output = output, read = read, written = written, reasoning = reasoning))

  private def spent(input: Long, output: Long, read: Long, written: Long, reasoning: Long): AiUsage =
    AiUsage(
      input = AiUsage.Tokens.of(input),
      output = AiUsage.Tokens.of(output),
      cacheRead = AiUsage.Tokens.of(read),
      cacheWrite = AiUsage.Tokens.of(written),
      reasoning = AiUsage.Tokens.of(reasoning)
    )

  private val claudeUsage =
    """{"input_tokens":1200,"output_tokens":80,"cache_creation_input_tokens":300,"cache_read_input_tokens":500}"""

  private def claude(content: String, stop: String, usage: String = claudeUsage): String =
    s"""{"id":"msg_01zz","type":"message","role":"assistant","model":"claude-sonnet-4-5-20250929","content":[$content],"stop_reason":"$stop","stop_sequence":null,"usage":$usage}"""

  private def openai(message: String, finish: String): String =
    s"""{"id":"chatcmpl-zz1","object":"chat.completion","created":1761900000,"model":"gpt-5-2025-08-07","choices":[{"index":0,"message":$message,"logprobs":null,"finish_reason":"$finish"}],"usage":{"prompt_tokens":900,"completion_tokens":40,"total_tokens":940,"prompt_tokens_details":{"cached_tokens":256,"audio_tokens":0},"completion_tokens_details":{"reasoning_tokens":12,"audio_tokens":0,"accepted_prediction_tokens":0,"rejected_prediction_tokens":0}},"system_fingerprint":"fp_zz"}"""

  test(
    "anthropic: text and two tool calls; a call's input in the order master sent it back; cache tokens in the input"
  ):
    val body = claude(
      content =
        """{"type":"text","text":"Let me look."},{"type":"tool_use","id":"toolu_01","name":"search","input":{"query":"tin","topics":["trade"],"tags":["Tin Trade"],"authors":[],"status":["current"],"from":-3000,"to":-1000,"limit":5}},{"type":"tool_use","id":"toolu_02","name":"facets","input":{"field":"tags","prefix":"Tin"}}""",
      stop = "tool_use"
    )
    assertEquals(
      AnthropicAnswer(url, answered(200, body)).turn,
      Right(
        AiTurn(
          Some(AiTurn.Text("Let me look.")),
          Vector(
            AiTool.Call(
              AiTool.Call.Id("toolu_01"),
              AiTool.Name("search"),
              AiTool.Call.Input(
                """{"topics":["trade"],"tags":["Tin Trade"],"query":"tin","to":-1000,"authors":[],"status":["current"],"from":-3000,"limit":5}"""
              )
            ),
            AiTool.Call(
              AiTool.Call.Id("toolu_02"),
              AiTool.Name("facets"),
              AiTool.Call.Input("""{"field":"tags","prefix":"Tin"}""")
            )
          ),
          AiStop.ToolUse,
          usage(input = 2000L, output = 80L, read = 500L, written = 300L, reasoning = 0L),
          Some(AiTurn.ServedBy("claude-sonnet-4-5-20250929"))
        )
      )
    )

  test("anthropic: an error in a 200 answer, an empty error body, a body without its usage"):
    assertEquals(
      AnthropicAnswer(
        url,
        answered(200, """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""")
      ).turn,
      Left(AiFailure.Answered(url, AiHttp.Answer.Status(200), AiFailure.Reason("Overloaded")))
    )
    assertEquals(
      AnthropicAnswer(url, answered(500, "")).turn,
      Left(AiFailure.Answered(url, AiHttp.Answer.Status(500), AiFailure.Reason("")))
    )
    val unused =
      claude(content = """{"type":"text","text":"x"}""", stop = "end_turn").replace(""","usage":""" + claudeUsage, "")
    assertEquals(
      AnthropicAnswer(url, answered(200, unused)).turn,
      Left(AiFailure.Unreadable(url, AiFailure.Reason("error: missing required field")))
    )

  test("openai: a call without an id is numbered, one without a name is unknown; tokens as the upstream counts"):
    val body = openai(
      message =
        """{"role":"assistant","content":"Looking.","tool_calls":[{"type":"function","function":{"name":"search","arguments":"{\"query\":\"tin\"}"}},{"id":"c2","type":"function","function":{"arguments":"{}"}}]}""",
      finish = "tool_calls"
    )
    assertEquals(
      ChatAnswer(url, answered(200, body)).turn,
      Right(
        AiTurn(
          Some(AiTurn.Text("Looking.")),
          Vector(
            AiTool.Call(AiTool.Call.Id("call_0"), AiTool.Name("search"), AiTool.Call.Input("""{"query":"tin"}""")),
            AiTool.Call(AiTool.Call.Id("c2"), AiTool.Name("unknown"), AiTool.Call.Input("{}"))
          ),
          AiStop.ToolUse,
          usage(input = 900L, output = 40L, read = 256L, written = 0L, reasoning = 12L),
          Some(AiTurn.ServedBy("gpt-5-2025-08-07"))
        )
      )
    )

  test("openai: what an error answer says, as master read it"):
    def said(status: Int, body: String): Either[AiFailure, AiTurn] = ChatAnswer(url, answered(status, body)).turn
    val long = "x" * 600
    assertEquals(
      Vector(
        said(
          500,
          """{"error":{"message":"The server had an error while processing your request.","type":"server_error","param":null,"code":null}}"""
        ),
        said(500, """{"error":{"type":"server_error","code":null}}"""),
        said(500, """{"error":null}"""),
        said(400, long)
      ),
      Vector(
        "The server had an error while processing your request.",
        """statusCode: 500, response: {"error":{"type":"server_error","code":null}}""",
        """{"error":null}""",
        "x" * 500
      ).zip(Vector(500, 500, 500, 400))
        .map((reason, status) =>
          Left(AiFailure.Answered(url, AiHttp.Answer.Status.of(status), AiFailure.Reason.of(reason)))
        )
    )

  test("anthropic: an unreadable answer that reports its usage is charged with it, one without is not"):
    val unknown = claude(content = """{"type":"hologram"}""", stop = "end_turn")
    val unreadable = AiFailure.Unreadable(url, AiFailure.Reason("error: missing required field"))
    assertEquals(
      AnthropicAnswer(url, answered(200, unknown)).turn,
      Left(
        AiFailure.Charged(unreadable, spent(input = 2000L, output = 80L, read = 500L, written = 300L, reasoning = 0L))
      )
    )
    val unpriced = unknown.replace(""","usage":""" + claudeUsage, "")
    assertEquals(
      AnthropicAnswer(url, answered(200, unpriced)).turn,
      Left(AiFailure.Unreadable(url, AiFailure.Reason("error: missing required field")))
    )

  test("openai: a choice without its role and an answer without its usage, named by their path"):
    val roleless = openai(message = """{"content":"x"}""", finish = "stop")
    val unused = openai(message = """{"role":"assistant","content":"x"}""", finish = "stop")
      .replaceAll(""","usage":\{.*\}\},"system""", ""","system""")
    assertEquals(
      ChatAnswer(url, answered(200, roleless)).turn,
      Left(
        AiFailure.Charged(
          AiFailure.Unreadable(url, AiFailure.Reason("choices[0].message.role: missing required field")),
          spent(input = 900L, output = 40L, read = 256L, written = 0L, reasoning = 12L)
        )
      )
    )
    assertEquals(
      ChatAnswer(url, answered(200, unused)).turn,
      Left(AiFailure.Unreadable(url, AiFailure.Reason("usage: missing required field")))
    )
