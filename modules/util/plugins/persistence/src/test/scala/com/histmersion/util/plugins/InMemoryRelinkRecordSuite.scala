package com.histmersion
package util.plugins

final class InMemoryRelinkRecordSuite extends RelinkRecordContract:
  def recording(recorded: Option[LinkedPlugins.Recorded]): RelinkRecord = RelinkRecord.InMemory(recorded)
