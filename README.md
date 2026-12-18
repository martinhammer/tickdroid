# Tickdroid

Tickdroid is the Android companion app for [Tickbuddy](https://github.com/martinhammer/tickbuddy), the daily habit and event tracker for Nextcloud. Please note that Tickdroid cannot be used as a standalone application, as it relies on the Tickbuddy/Nextcloud back-end.

Tickdroid lets you keep track of what happens each day, such as your meditation, exercise, or how many cups of coffee you had. Your scripts and AI agents can also log to Tickbuddy automatically, for example to record nightly backups, and their entries show up in Tickdroid too. Tickbuddy and Tickdroid are flexible: use them for habits, chores, keeping an eye on automations, or anything else that matters to you. Over time, analyse patterns and statistics with Tickbuddy’s built-in analytics.

Tickdroid is available via the F-Droid app store.

[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/com.martinhammer.tickdroid)

You can learn more Tickdroid and Tickbuddy over at [tickbuddy.app](https://tickbuddy.app).

### Features

Key features available now:
* Authenticate against Nextcloud server and verify that Tickbuddy is installed
* Two-way sync with Tickbuddy back-end
* Two screens to view and log your data: Today and Journal
* Four track types: Yes/No, Counter, Number, Choice
* Add / remove / rename / toggle private / reorder / archive tracks / manage goals
* Custom colours and emoji icons for tracks
* Goals with a progress ring around each track's badge on Today screen
* Settings to control editable days, light / dark theme setting, journal screen layout, journal grid density
* Landscape mode is handled gracefully
* Three types of home screen widgets

Many more features are planned for the future, check out the [product roadmap](https://tickbuddy.app/features/#roadmap). Get in touch if you have any requests or suggestions.

### Motivation

Tickdroid/Tickbuddy started as a habit tracker for Nextcloud, motivated by the lack of such an app in the Nextcloud ecosystem. Whilst habit tracking is still the major use case, they have been evolving towards a more flexible "daily everything-tracker" concept which supports many use cases beyond its original scope, in particular via integration with automations and AI agents.

The original inspiration for Tickbuddy and Tickdroid was the "one-bit journal" Android app [Tickmate](https://f-droid.org/en/packages/de.smasi.tickmate/).

This is a personal hobby project. Significant portion of the code has been written by Claude Code.

### Found a bug? Do you have a suggestion?

Feel free to get in touch and/or submit an issue.

### Screenshots

<table>
  <tr>
    <td align="center" valign="top" width="33%">
      <img src="screenshots/Today_20261214_01.png" width="240" alt="Today screen, light theme"><br>
      <sub>Today screen – light theme, default colours and headings</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="screenshots/Today_20261214_02.png" width="240" alt="Today screen, dark theme, with icons"><br>
      <sub>Today screen – dark theme, with custom colours and emojis</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="screenshots/Widgets_20261122_01.png" width="240" alt="Home screen with different types of widgets"><br>
      <sub>Home screen with widgets</sub>
    </td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%">
      <img src="screenshots/Journal_20261122_01.png" width="240" alt="Journal screen, light theme, days down"><br>
      <sub>Journal screen – light theme, days down, default colours and headings</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="screenshots/Journal_20261122_02.png" width="240" alt="Journal screen, light theme, tracks down"><br>
      <sub>Journal screen – light theme, tracks down, default colours and headings</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="screenshots/Journal_20261122_03.png" width="240" alt="Journal screen, dark theme, emoji headings"><br>
      <sub>Journal screen – dark theme, days down, emojis as headings and custom colours</sub>
    </td>
  </tr>
  <tr>
    <td align="center" valign="top">
      <img src="screenshots/Settings_20261122_01.png" width="240" alt="App settings screen"><br>
      <sub>App settings</sub>
    </td>
    <td align="center" valign="top">
      <img src="screenshots/Tracks_20261214_01.png" width="240" alt="Track settings list"><br>
      <sub>Track settings – list</sub>
    </td>
    <td align="center" valign="top">
      <img src="screenshots/Tracks_20261214_02.png" width="240" alt="Individual track settings"><br>
      <sub>Track settings – individual track</sub>
    </td>
  </tr>
</table>
