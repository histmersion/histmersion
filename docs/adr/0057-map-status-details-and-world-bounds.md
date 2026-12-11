# Preserve map status details and the original world bounds

Map status reports actual usable disk bytes, configured focus regions and the two built-in
style states. Style requirements are compared with the available vector archive's recorded
omissions. An absent or unreadable vector produces no invented omissions. Legacy metadata
retains its original hints, and missing physical names are described separately. These pure
transformations keep the original wording, ordering and singular/plural forms.

The keyword `world` means the original application's rectangle from longitude -180 to 180
and latitude -85.05 to 85.05. It is not a request for numeric bounds -180,-90,180,90; those
explicit bounds remain valid. Configured focus coordinates are parsed once and rendered as
canonical numeric bounds for status, matching the original service.

The sea-floor oracle uses the keyword `world` directly for ETOPO1. Reusing the reference's
already resolved numeric bbox had hidden the wrong default latitude limits. The stronger
comparison reproduced a four-byte archive-length difference before this fix and now checks
every original archive byte without changing the reference. Interior GEBCO gap tests use an
explicit rectangle containing the entire tile, rather than assuming `world` includes its
projection edge.

Free-space and cache failures receive safe basemap wording; status never reports absolute
filesystem paths. The API has the original four status fields again. Their requiredness and
the style's required `missing` array follow the existing wire-record rule, with those schema
differences stated explicitly in the contract comparison.
