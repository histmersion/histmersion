package com.histmersion
package domain.catalogue.gazetteer

import util.jobs.Job

object GazetteerJobKinds:
  def Init: Job.Kinds.Entry =
    Job.Kinds.Entry(Job.Kind("init"), Job.Kinds.Name("Import reference data"), Job.Kinds.Stoppable.Yes)

  def PlacesFetch: Job.Kinds.Unstoppable =
    Job.Kinds.Unstoppable(Job.Kind("places-fetch"), Job.Kinds.Name("Download a gazetteer"))

  def PlacesHierarchy: Job.Kinds.Unstoppable =
    Job.Kinds.Unstoppable(Job.Kind("places-hierarchy"), Job.Kinds.Name("Work out which places lie inside which"))

  def SiteTypes: Job.Kinds.Unstoppable =
    Job.Kinds.Unstoppable(Job.Kind("site-types"), Job.Kinds.Name("Look up site types"))
