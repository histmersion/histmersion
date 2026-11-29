package com.histmersion
package plugins.media

import com.histmersion.plugin.Plugin
import com.histmersion.lint.{tolerated, LintRule}
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class SmithsonianPlugin extends KeyedPlugin(KeyedPlugin.Id("media-smithsonian"), KeyedPlugin.Name("smithsonian")):
  protected def collection(c: KeyedPlugin.Config, key: Option[KeyedCollection.Key], ctx: Plugin.Context) =
    SmithsonianCollection(c.media.smithsonian, key)
