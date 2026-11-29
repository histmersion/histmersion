package com.histmersion
package util.plugins
import com.histmersion.util.problem.Problem

import com.histmersion.util.plugins.PluginKit
import com.histmersion.api.plugins.PluginSet

import java.io.OutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.jar.{JarEntry, JarOutputStream}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
object PluginSetResource:
  private val MetadataPath = "META-INF/native-image/com.histmersion/plugin-set/reachability-metadata.json"
  private val Metadata = s"""{\n  "resources": [ { "glob": "${PluginSet.Resource}" } ]\n}\n"""

  private val EntryTime = 315532800000L

  def load(loader: ClassLoader): Either[Problem, Option[PluginSet]] =
    Option(loader.getResourceAsStream(PluginSet.Resource)) match
      case None     => Right(None)
      case Some(in) =>
        try PluginKit.parseSet(String(in.readAllBytes(), UTF_8)).map(Some(_))
        finally in.close()

  def writeJar(out: OutputStream, set: PluginSet): Unit =
    val jar = JarOutputStream(out)
    try
      def entry(name: String, text: String): Unit =
        val e = JarEntry(name)
        e.setTime(EntryTime)
        jar.putNextEntry(e)
        jar.write(text.getBytes(UTF_8))
        jar.closeEntry()
      entry("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nCreated-By: Histmersion relink\r\n\r\n")
      entry(PluginSet.Resource, PluginKit.renderSet(set) + "\n")
      entry(MetadataPath, Metadata)
    finally jar.finish()
