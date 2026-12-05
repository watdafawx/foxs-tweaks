### Hologram screen effects work with Iris shader packs

- Gravity lens, Shockwave and Heat haze layers now also draw while an Iris shader pack is on, instead of switching off.
  They bend the pack's finished picture; things in front of them, the first-person hand included, are left alone.
  Checked with BSL, Complementary Reimagined, Complementary Unbound, Photon and Bliss.
- New setting `hologramScreenFxWithShaders` (Holograms section, default on) turns them off under shader packs if a pack
  shows artifacts. The editor's "Screen effects are off while an Iris shader pack is on" notice now only appears when
  this setting is off.
- The effects copy only the part of the screen they cover instead of the whole frame, and put every GL binding and
  setting back as they found it.
