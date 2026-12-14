package com.histmersion
package architecture.canaries.imports

trait Port:
  def count: Int

object Port:
  def live: Port = new Live

  final private class Live extends Port:
    def count: Int = 1

  final class InMemory extends Port:
    def count: Int = 1
