package com.histmersion.upstreams.wikidata

import com.histmersion.plugin.api.{Plugin, WikidataId}

object WikidataClasses:
  type ClassLabel = ClassLabel.T
  object ClassLabel extends Plugin.Value[String]
  type WikidataText = WikidataText.T
  object WikidataText extends Plugin.Value[String]

  def parse(text: WikidataText): Vector[(WikidataId, ClassLabel)] =
    text.plain
      .split(",")
      .toVector
      .flatMap { entry =>
        entry.split(":", 2).toVector.map(_.trim) match
          case Vector(id, label) if id.matches("Q[1-9][0-9]*") && label.nonEmpty =>
            Some(WikidataId.of(id) -> ClassLabel.of(label))
          case _ => None
      }
      .distinctBy(_._1)
