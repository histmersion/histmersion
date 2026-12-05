package com.histmersion.util.runtime

trait Live[A]:
  def current: A

object Live:
  def fixed[A](value: A): Live[A] = new Live[A]:
    def current: A = value

  def of[A](graph: Graph[?, ?], hot: Hot[A]): Live[A] = new Live[A]:
    def current: A = graph.pinned(hot.value)
