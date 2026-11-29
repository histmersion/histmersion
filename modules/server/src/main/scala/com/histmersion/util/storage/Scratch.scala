package com.histmersion
package util.storage

trait Scratch extends AutoCloseable:
  def store: Store
  def close(): Unit
