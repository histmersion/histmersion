package com.histmersion.domain.library.canary

final class Shout:
  def say(texts: List[String]): Unit = texts.foreach(text => println(text))
