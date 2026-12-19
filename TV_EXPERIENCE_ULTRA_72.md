# TV Experience ULTRA — 72-feature implementation specification

## Identity lock
- Keep the existing Android application label exactly: **Kurdish TV+**.
- Keep the Android application ID exactly: `com.kurdish.tv`.
- Do not rename the repository, package, launcher activity, or existing bot.
- Any legacy placeholder text reading `HawezHD` in future UI work must display the existing application name, **Kurdish TV+**, instead.

## Reference design
Use the two user-provided screenshots as visual references:
- Channel browser: translucent purple/blue panel, numbered channel rows, clear selected state, category/search controls.
- Info bar: wide translucent blue/purple broadcast strip with channel number, name, LIVE state, quality/codec/audio badges, time, connection and signal indicators.
Adapt responsively for Android TV, phone, tablet and in-car screens.

## Presentation foundation added
`TvExperienceSettings.java` stores the selected list style, color palette, info-bar style and volume style. It defines 8 list styles, 8 palettes, 5 info-bar variants and 2 volume variants. This is a settings foundation; it is not yet wired into the screens.

## 72 requested capabilities and acceptance areas
1. Eight channel-list styles.
2. Eight UI color themes.
3. Combined list and Info Bar (reference style 2).
4. Color-button Info Bar controls.
5. Extended Info Bar / dual INFO layout.
6. Two volume overlay styles.
7. LED-style channel number.
8. Category popup.
9. Resolution and card-duration display.
10. H branding and Hawez SPORT logos.
11. Startup screen.
12. First-installation wizard.
13. Kurdish, Arabic and English.
14. Responsive phone, tablet and automotive layouts.
15. HLS, DASH/MPD and DRM where provider-supported.
16. Backup stream URLs.
17. Fast channel switching.
18. Timeshift where source supports catch-up.
19. Multi-view where device/network permits.
20. Channel preview in the list.
21. Recall / previous channel.
22. Audio and subtitle track selection.
23. Video zoom modes.
24. Buffer controls/status.
25. Weak-network warning.
26. No-signal and tuning states.
27. “Still watching?” prompt.
28. Radio mode and visualizer.
29. Channel editing.
30. PIN lock.
31. Family profiles.
32. Number keys 1–4 as alternatives to color keys.
33. Keyboard search.
34. Voice search.
35. Phone remote control.
36. Receiver-style menu.
37. Signal information.
38. Five-day weather (requires a configured weather source).
39. System information.
40. Tools.
41. Plugins.
42. Settings.
43. Match alerts.
44. Match results.
45. Prayer times and dhikr.
46. Ramadan section.
47. Launcher integration.
48. Hawez Web browser.
49. Android TV home-channel integration.
50. Issue reporting.
51. Automatic device code.
52. Welcome page.
53. Mobile exit/close behavior.
54. Stream-link protection and VPN policy (must not interfere with legitimate privacy tools).
55. Cached channel list during server outage.
56. In-app update flow.
57. Notifications and messages.
58. VOD.
59. Enter VOD by long-pressing OK.
60. Continue watching.
61. Next episode.
62. Skip intro.
63. Movie requests.
64. VOD channels.
65. Calendar.
66. Cast where supported.
67. Seek backward/forward by 10/30 seconds.
68. Playback speed where supported.
69. Collections.
70. Mobile QR pairing.
71. VOD statistics.
72. Playlist import.

## Engineering and safety constraints
- Never invent stream URLs, DRM credentials, match scores, weather, prayer times, or signal metrics.
- DRM, catch-up/Timeshift, multi-view, casting, playback speed and seeking depend on provider metadata, codec/device support and source permissions.
- Never bypass provider authentication, DRM, paywalls or access controls.
- Cache only public/authorized channel metadata; do not persist private provider session tokens in source control.
- Each capability must have a real UI action, state handling, error/empty state and tests before it is marked complete.
- Build and device-test on Android TV and a phone before publishing a release APK.

## Current status
The existing app already has a native Android/Media3 player, channel drawer, favorites, search and source fallback logic. The 72-item list is the requested scope, not a claim that all 72 features are already implemented.
