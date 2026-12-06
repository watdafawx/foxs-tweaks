Data Workbench, Missing tab: rows that a plain crop entry cannot fix are now marked instead of offered a misleading fix.
A row gets an *Own data* tag when a crop already takes the item only with specific stack data, and an *Own hook* tag
when another mod makes the item's crop itself (Mystical Everything's `everything_crop`). Fix is greyed with a tooltip
that says why, Fix all skips those rows (and its count excludes them), and the server refuses them too. Edit still opens
the crop editor for a hand-made entry.
