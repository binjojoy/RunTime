# RunTime Icon Resource Map

Authoritative UI reference: `design_ref/final/final_ui/` (local reference only; never shipped). This document maps every Material Symbols Rounded icon name used in the final UI HTML to the native Android vector drawables bundled in `app/src/main/res/drawable/`. No Google Fonts, icon font, or runtime network dependency is used.

## Canonical Material Symbols Rounded mapping (112 names)

Every HTML icon name maps to exactly one canonical outlined resource: `@drawable/ic_<name>.xml` (Material Symbols Rounded, `wght 300`, `FILL 0`, 24dp viewport 960). Where the final HTML applies `.icon-filled` (notably the selected bottom-navigation destination and filled status marks), use its paired filled resource `@drawable/ic_<name>_filled.xml` (`wght 400`, `FILL 1`). Both variants are white-filled vectors and must receive an explicit tint from the caller (`android:tint`, `app:iconTint`, `android:drawableTint`, or a programmatic tint); never rely on a built-in tint.

| HTML icon name | Canonical outlined resource | Filled variant (`.icon-filled`) |
|---|---|---|
| `add` | `@drawable/ic_add` | `@drawable/ic_add_filled` |
| `add_road` | `@drawable/ic_add_road` | `@drawable/ic_add_road_filled` |
| `alt_route` | `@drawable/ic_alt_route` | `@drawable/ic_alt_route_filled` |
| `arrow_back` | `@drawable/ic_arrow_back` | `@drawable/ic_arrow_back_filled` |
| `arrow_downward` | `@drawable/ic_arrow_downward` | `@drawable/ic_arrow_downward_filled` |
| `arrow_forward` | `@drawable/ic_arrow_forward` | `@drawable/ic_arrow_forward_filled` |
| `arrow_upward` | `@drawable/ic_arrow_upward` | `@drawable/ic_arrow_upward_filled` |
| `autorenew` | `@drawable/ic_autorenew` | `@drawable/ic_autorenew_filled` |
| `bookmark` | `@drawable/ic_bookmark` | `@drawable/ic_bookmark_filled` |
| `broken_image` | `@drawable/ic_broken_image` | `@drawable/ic_broken_image_filled` |
| `bus_alert` | `@drawable/ic_bus_alert` | `@drawable/ic_bus_alert_filled` |
| `check` | `@drawable/ic_check` | `@drawable/ic_check_filled` |
| `check_circle` | `@drawable/ic_check_circle` | `@drawable/ic_check_circle_filled` |
| `chevron_right` | `@drawable/ic_chevron_right` | `@drawable/ic_chevron_right_filled` |
| `close` | `@drawable/ic_close` | `@drawable/ic_close_filled` |
| `cloud_alert` | `@drawable/ic_cloud_alert` | `@drawable/ic_cloud_alert_filled` |
| `cloud_done` | `@drawable/ic_cloud_done` | `@drawable/ic_cloud_done_filled` |
| `cloud_off` | `@drawable/ic_cloud_off` | `@drawable/ic_cloud_off_filled` |
| `code` | `@drawable/ic_code` | `@drawable/ic_code_filled` |
| `contrast` | `@drawable/ic_contrast` | `@drawable/ic_contrast_filled` |
| `dark_mode` | `@drawable/ic_dark_mode` | `@drawable/ic_dark_mode_filled` |
| `delete` | `@drawable/ic_delete` | `@drawable/ic_delete_filled` |
| `delete_outline` | `@drawable/ic_delete_outline` | `@drawable/ic_delete_outline_filled` |
| `departure_board` | `@drawable/ic_departure_board` | `@drawable/ic_departure_board_filled` |
| `description` | `@drawable/ic_description` | `@drawable/ic_description_filled` |
| `directions_bus` | `@drawable/ic_directions_bus` | `@drawable/ic_directions_bus_filled` |
| `directions_walk` | `@drawable/ic_directions_walk` | `@drawable/ic_directions_walk_filled` |
| `download` | `@drawable/ic_download` | `@drawable/ic_download_filled` |
| `edit` | `@drawable/ic_edit` | `@drawable/ic_edit_filled` |
| `error` | `@drawable/ic_error` | `@drawable/ic_error_filled` |
| `error_outline` | `@drawable/ic_error_outline` | `@drawable/ic_error_outline_filled` |
| `expand_less` | `@drawable/ic_expand_less` | `@drawable/ic_expand_less_filled` |
| `expand_more` | `@drawable/ic_expand_more` | `@drawable/ic_expand_more_filled` |
| `explore` | `@drawable/ic_explore` | `@drawable/ic_explore_filled` |
| `explore_off` | `@drawable/ic_explore_off` | `@drawable/ic_explore_off_filled` |
| `filter_list_off` | `@drawable/ic_filter_list_off` | `@drawable/ic_filter_list_off_filled` |
| `flag` | `@drawable/ic_flag` | `@drawable/ic_flag_filled` |
| `folder_off` | `@drawable/ic_folder_off` | `@drawable/ic_folder_off_filled` |
| `gps_fixed` | `@drawable/ic_gps_fixed` | `@drawable/ic_gps_fixed_filled` |
| `gps_not_fixed` | `@drawable/ic_gps_not_fixed` | `@drawable/ic_gps_not_fixed_filled` |
| `gps_off` | `@drawable/ic_gps_off` | `@drawable/ic_gps_off_filled` |
| `hail` | `@drawable/ic_hail` | `@drawable/ic_hail_filled` |
| `help_outline` | `@drawable/ic_help_outline` | `@drawable/ic_help_outline_filled` |
| `history` | `@drawable/ic_history` | `@drawable/ic_history_filled` |
| `home` | `@drawable/ic_home` | `@drawable/ic_home_filled` |
| `hourglass_empty` | `@drawable/ic_hourglass_empty` | `@drawable/ic_hourglass_empty_filled` |
| `hourglass_top` | `@drawable/ic_hourglass_top` | `@drawable/ic_hourglass_top_filled` |
| `inbox` | `@drawable/ic_inbox` | `@drawable/ic_inbox_filled` |
| `info` | `@drawable/ic_info` | `@drawable/ic_info_filled` |
| `ios_share` | `@drawable/ic_ios_share` | `@drawable/ic_ios_share_filled` |
| `keyboard_arrow_down` | `@drawable/ic_keyboard_arrow_down` | `@drawable/ic_keyboard_arrow_down_filled` |
| `keyboard_arrow_up` | `@drawable/ic_keyboard_arrow_up` | `@drawable/ic_keyboard_arrow_up_filled` |
| `layers` | `@drawable/ic_layers` | `@drawable/ic_layers_filled` |
| `light_mode` | `@drawable/ic_light_mode` | `@drawable/ic_light_mode_filled` |
| `link_off` | `@drawable/ic_link_off` | `@drawable/ic_link_off_filled` |
| `location_disabled` | `@drawable/ic_location_disabled` | `@drawable/ic_location_disabled_filled` |
| `location_off` | `@drawable/ic_location_off` | `@drawable/ic_location_off_filled` |
| `location_on` | `@drawable/ic_location_on` | `@drawable/ic_location_on_filled` |
| `location_searching` | `@drawable/ic_location_searching` | `@drawable/ic_location_searching_filled` |
| `lock` | `@drawable/ic_lock` | `@drawable/ic_lock_filled` |
| `more_vert` | `@drawable/ic_more_vert` | `@drawable/ic_more_vert_filled` |
| `my_location` | `@drawable/ic_my_location` | `@drawable/ic_my_location_filled` |
| `navigation` | `@drawable/ic_navigation` | `@drawable/ic_navigation_filled` |
| `north_east` | `@drawable/ic_north_east` | `@drawable/ic_north_east_filled` |
| `notifications` | `@drawable/ic_notifications` | `@drawable/ic_notifications_filled` |
| `notifications_active` | `@drawable/ic_notifications_active` | `@drawable/ic_notifications_active_filled` |
| `notifications_off` | `@drawable/ic_notifications_off` | `@drawable/ic_notifications_off_filled` |
| `offline_pin` | `@drawable/ic_offline_pin` | `@drawable/ic_offline_pin_filled` |
| `palette` | `@drawable/ic_palette` | `@drawable/ic_palette_filled` |
| `pause` | `@drawable/ic_pause` | `@drawable/ic_pause_filled` |
| `pause_circle` | `@drawable/ic_pause_circle` | `@drawable/ic_pause_circle_filled` |
| `person` | `@drawable/ic_person` | `@drawable/ic_person_filled` |
| `pin_drop` | `@drawable/ic_pin_drop` | `@drawable/ic_pin_drop_filled` |
| `place` | `@drawable/ic_place` | `@drawable/ic_place_filled` |
| `play_arrow` | `@drawable/ic_play_arrow` | `@drawable/ic_play_arrow_filled` |
| `policy` | `@drawable/ic_policy` | `@drawable/ic_policy_filled` |
| `polyline` | `@drawable/ic_polyline` | `@drawable/ic_polyline_filled` |
| `progress_activity` | `@drawable/ic_progress_activity` | `@drawable/ic_progress_activity_filled` |
| `radio_button_checked` | `@drawable/ic_radio_button_checked` | `@drawable/ic_radio_button_checked_filled` |
| `radio_button_unchecked` | `@drawable/ic_radio_button_unchecked` | `@drawable/ic_radio_button_unchecked_filled` |
| `refresh` | `@drawable/ic_refresh` | `@drawable/ic_refresh_filled` |
| `report_problem` | `@drawable/ic_report_problem` | `@drawable/ic_report_problem_filled` |
| `restore` | `@drawable/ic_restore` | `@drawable/ic_restore_filled` |
| `route` | `@drawable/ic_route` | `@drawable/ic_route_filled` |
| `rule` | `@drawable/ic_rule` | `@drawable/ic_rule_filled` |
| `save` | `@drawable/ic_save` | `@drawable/ic_save_filled` |
| `schedule` | `@drawable/ic_schedule` | `@drawable/ic_schedule_filled` |
| `science` | `@drawable/ic_science` | `@drawable/ic_science_filled` |
| `search` | `@drawable/ic_search` | `@drawable/ic_search_filled` |
| `search_off` | `@drawable/ic_search_off` | `@drawable/ic_search_off_filled` |
| `sensors` | `@drawable/ic_sensors` | `@drawable/ic_sensors_filled` |
| `settings` | `@drawable/ic_settings` | `@drawable/ic_settings_filled` |
| `shield` | `@drawable/ic_shield` | `@drawable/ic_shield_filled` |
| `signal_cellular_alt` | `@drawable/ic_signal_cellular_alt` | `@drawable/ic_signal_cellular_alt_filled` |
| `signal_cellular_alt_1_bar` | `@drawable/ic_signal_cellular_alt_1_bar` | `@drawable/ic_signal_cellular_alt_1_bar_filled` |
| `slow_motion_video` | `@drawable/ic_slow_motion_video` | `@drawable/ic_slow_motion_video_filled` |
| `speed` | `@drawable/ic_speed` | `@drawable/ic_speed_filled` |
| `stop_circle` | `@drawable/ic_stop_circle` | `@drawable/ic_stop_circle_filled` |
| `storage` | `@drawable/ic_storage` | `@drawable/ic_storage_filled` |
| `summarize` | `@drawable/ic_summarize` | `@drawable/ic_summarize_filled` |
| `swap_horiz` | `@drawable/ic_swap_horiz` | `@drawable/ic_swap_horiz_filled` |
| `swap_vert` | `@drawable/ic_swap_vert` | `@drawable/ic_swap_vert_filled` |
| `sync` | `@drawable/ic_sync` | `@drawable/ic_sync_filled` |
| `timeline` | `@drawable/ic_timeline` | `@drawable/ic_timeline_filled` |
| `track_changes` | `@drawable/ic_track_changes` | `@drawable/ic_track_changes_filled` |
| `traffic` | `@drawable/ic_traffic` | `@drawable/ic_traffic_filled` |
| `tune` | `@drawable/ic_tune` | `@drawable/ic_tune_filled` |
| `verified_user` | `@drawable/ic_verified_user` | `@drawable/ic_verified_user_filled` |
| `warning` | `@drawable/ic_warning` | `@drawable/ic_warning_filled` |
| `wifi` | `@drawable/ic_wifi` | `@drawable/ic_wifi_filled` |
| `wifi_off` | `@drawable/ic_wifi_off` | `@drawable/ic_wifi_off_filled` |
| `wrong_location` | `@drawable/ic_wrong_location` | `@drawable/ic_wrong_location_filled` |

## Bespoke inline SVG artwork and custom views

These final HTML inline `<svg>` elements are not Material Symbols glyphs and are implemented as offline bespoke vectors or native drawing:

| Final HTML artwork | Native resource / implementation | Notes |
|---|---|---|
| Home brand bus mark (26px inline SVG) | `@drawable/ic_runtime_bus_mark` | 26dp vector, 24 viewport, exact `rect`/`line`/`circle` geometry and stroke widths from the final Home header; white strokes/fills tinted `@color/rt_primary`. Used by `view_top_bar_brand.xml`. |
| Splash / Welcome bus-on-stand mark (48px inline SVG) | `@drawable/ic_runtime_splash_mark` and `@drawable/ic_splash_icon` | 48dp four-color vector using RunTime Sage token references; `ic_splash_icon` is the 108dp centered/scaled splash-screen wrapper. Used by `Theme.RunTime.Splash` (`windowSplashScreenAnimatedIcon`). |
| Compass dial (220px inline SVG, dashed ring + N/E/S/W labels) | `@drawable/ic_compass_dial` | 220dp vector; cardinal labels converted to vector outlines from bundled DM Sans Medium glyphs (DM Sans licensing permits bundling) and colored with RunTime Sage tokens (`rt_error_text` N, `rt_primary` E, `rt_on_surface_variant` S/W, `rt_outline_variant` ring). |
| Compass needle + hub / static center dot | `@drawable/ic_compass_needle`, `@drawable/ic_compass_center_dot` | 220dp needle rotates natively from live bearing; hub uses `rt_surface`, north needle `rt_primary`, south needle `rt_track_muted`; static center dot is the honest unavailable state. |
| Live timeline speed gauge (72px inline SVG) | `@drawable/ic_speed_gauge` | 72dp vector with `rt_track_muted` track arc, `rt_primary` active arc, `rt_error_text` needle, and `rt_on_surface` hub; dynamic arc sweep/rotation is applied natively from live speed/state (no hardcoded sample speed). |
| Journey summary speed profile chart (340x120 inline SVG) | Dynamic `SpeedProfileView` (Canvas) | Never copy the design sample axis/stop labels or points. The chart draws only stored accepted non-synthetic telemetry samples, and renders an unavailable state when there are not enough samples. |
| Onboarding illustration (48px inline SVG in interactive prototype) | Covered by `@drawable/ic_runtime_splash_mark` / `@drawable/ic_splash_icon` | Same bus-on-stand geometry as the splash mark; onboarding screen styling is UI-12 scope. |

## Non-design system resources

These drawables are Android system assets (notification small icons / notification actions / launcher adaptive icons) and are not part of the final HTML icon set: `ic_notif_play`, `ic_notif_pause`, `ic_notif_stop`, `ic_stat_tracking`, `ic_launcher_background`, `ic_launcher_foreground`.

## Generation and tinting rules

- Canonical vectors were generated offline from Material Symbols Rounded variable-font subsets at `opsz 24`: outlined axes `wght 300, FILL 0`; filled axes `wght 400, FILL 1`. Path data is converted to 24dp/960-viewport Android vectors; no runtime font or network access is required.
- Canonical vectors use `#FFFFFFFF` fills so callers control color through RunTime Sage theme tokens; bespoke vectors reference theme color resources directly where multi-color artwork is required.
- HTML icon geometry is not approximated or replaced with a different icon family; obsolete approximate drawables (`ic_add_circle`, `ic_add_location_alt`, `ic_near_me`, `ic_south`) were removed.
- Strings, labels, and content descriptions remain localized resources; icons are always paired with accessible labels or explicit `contentDescription="@null"` only when decorative and duplicated by a labelled control.
