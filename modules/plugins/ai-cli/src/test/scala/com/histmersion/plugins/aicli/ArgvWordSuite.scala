package com.histmersion
package plugins.aicli

import munit.FunSuite

final class ArgvWordSuite extends FunSuite:
  test("model and role names the runtimes take are plain words"):
    Vector("claude-opus-4-5", "claude-sonnet-4-5[1m]", "gpt-5.1-codex", "anthropic/claude-sonnet-4-5", "review-article")
      .foreach(name => assertEquals(name -> ArgvWord.of(name), name -> ArgvWord.Plain))

  test("a name that a command line could read as an option, or that carries spaces or controls, is refused"):
    Vector("--permission-mode", "-p", "", "a b", "model\nnext", "x;rm", "a=b")
      .foreach(name => assertEquals(name -> ArgvWord.of(name), name -> ArgvWord.Optionlike))
