package com.histmersion
package util.process

import java.io.{InputStream, OutputStream}
import java.util.concurrent.TimeUnit

trait RunningProcess:
  def pid: Processes.Pid
  def isAlive: Boolean

  def output: InputStream

  def input: OutputStream

  def waitFor(): ProcessResult.ExitCode

  def waitFor(timeout: Processes.WaitTimeout, unit: TimeUnit): Boolean

  def destroy(): Unit

  def destroyForcibly(): Unit
