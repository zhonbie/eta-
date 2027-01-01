package io.github.mangi.eta.ui.state

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.AgentToolsUiState
import io.github.mangi.eta.ui.model.ToolGroupUi
import io.github.mangi.eta.ui.model.ToolItemUi

internal fun buildToolsState(context: Context): AgentToolsUiState =
    AgentToolsUiState(
        groups = listOf(
            ToolGroupUi(
                id = "screen",
                title = context.getString(R.string.state_screens_and_controls_3f095b),
                tools = listOf(
                    ToolItemUi("observe_screen", context.getString(R.string.tool_ui_watch_the_screen_e70f2a), context.getString(R.string.tool_ui_read_the_current_node_and_attach_the_original_im_df1fec)),
                    ToolItemUi("present_to_user", context.getString(R.string.tool_present_to_user), context.getString(R.string.tool_present_to_user_description)),
                    ToolItemUi("release_gui", context.getString(R.string.tool_release_gui), context.getString(R.string.tool_release_gui_description)),
                    ToolItemUi("tap_element", context.getString(R.string.tool_ui_click_element_7a3d91), context.getString(R.string.tool_ui_click_on_the_most_recently_observed_node_b4cf5a)),
                    ToolItemUi("tap_area", context.getString(R.string.tool_ui_click_area_cbaa08), context.getString(R.string.tool_ui_click_by_coordinate_area_2ad961)),
                    ToolItemUi("long_press", context.getString(R.string.tool_ui_long_press_f7a417), context.getString(R.string.tool_ui_long_press_on_coordinates_or_elements_796384)),
                    ToolItemUi("swipe", context.getString(R.string.tool_ui_slide_3723aa), context.getString(R.string.tool_ui_perform_up_down_left_and_right_swipe_gestures_3ef0de)),
                    ToolItemUi("scroll", context.getString(R.string.tool_ui_scroll_220e68), context.getString(R.string.tool_ui_scroll_the_page_or_specify_a_node_83ab24)),
                ),
            ),
            ToolGroupUi(
                id = "text",
                title = context.getString(R.string.state_text_and_clipboard_3a7340),
                tools = listOf(
                    ToolItemUi("type_text", context.getString(R.string.tool_ui_enter_text_ae47ab), context.getString(R.string.tool_ui_type_text_summary)),
                    ToolItemUi("wait_for_text", context.getString(R.string.tool_ui_wait_for_text_9e9a54), context.getString(R.string.tool_ui_wait_for_the_specified_text_to_appear_on_the_scr_43f9b0)),
                    ToolItemUi("set_clipboard", context.getString(R.string.tool_set_clipboard), context.getString(R.string.ui_misc_tool_set_clipboard_desc)),
                    ToolItemUi("get_clipboard", context.getString(R.string.tool_get_clipboard), context.getString(R.string.ui_misc_tool_get_clipboard_desc)),
                ),
            ),
            ToolGroupUi(
                id = "web",
                title = context.getString(R.string.state_web_browsing_e56105),
                tools = listOf(
                    ToolItemUi("web_search", context.getString(R.string.tool_web_search), context.getString(R.string.tool_web_search_description)),
                    ToolItemUi("fetch_url", context.getString(R.string.tool_fetch_url), context.getString(R.string.tool_fetch_url_description)),
                    ToolItemUi("browser_use", context.getString(R.string.tool_ui_agent_browser_a66bd5), context.getString(R.string.tool_ui_open_web_pages_off_screen_and_keep_a_takeover_br_72972e)),
                ),
            ),
            ToolGroupUi(
                id = "app",
                title = context.getString(R.string.state_applications_and_systems_9624e6),
                tools = listOf(
                    ToolItemUi("search_apps", context.getString(R.string.tool_ui_search_apps_897fdf), context.getString(R.string.tool_ui_query_installed_applications_by_name_or_package__32b004)),
                    ToolItemUi("get_current_context", context.getString(R.string.tool_ui_time_and_location_693893), context.getString(R.string.tool_ui_read_system_time_and_recent_location_b9f4ae)),
                    ToolItemUi("launch_app", context.getString(R.string.tool_ui_open_app_7c65e7), context.getString(R.string.tool_ui_start_the_specified_package_name_or_application__beabff)),
                    ToolItemUi("open_uri", context.getString(R.string.tool_ui_open_with_app_32c24e), context.getString(R.string.tool_ui_explicitly_hand_over_links_or_deep_links_to_exte_35ff26)),
                    ToolItemUi("app_functions", context.getString(R.string.tool_app_functions), context.getString(R.string.tool_app_functions_description)),
                    ToolItemUi("press_key", context.getString(R.string.tool_ui_button_02eafa), context.getString(R.string.tool_ui_system_buttons_such_as_return_homepage_recent_ta_1b4cf0)),
                    ToolItemUi("open_system_panel", context.getString(R.string.tool_ui_system_panel_b0f7a3), context.getString(R.string.tool_ui_open_the_notification_bar_quick_settings_and_oth_5e51cf)),
                ),
            ),
            ToolGroupUi(
                id = "device_direct",
                title = context.getString(R.string.state_direct_access_to_equipment_eda92c),
                tools = listOf(
                    ToolItemUi("device_info", context.getString(R.string.ui_misc_tool_device_info), context.getString(R.string.ui_misc_tool_device_info_desc)),
                    ToolItemUi("device_control", context.getString(R.string.ui_misc_tool_device_control), context.getString(R.string.ui_misc_tool_device_control_desc)),
                    ToolItemUi("calendar", context.getString(R.string.ui_misc_tool_calendar), context.getString(R.string.ui_misc_tool_calendar_desc)),
                    ToolItemUi("alarm", context.getString(R.string.ui_misc_tool_alarm), context.getString(R.string.ui_misc_tool_alarm_desc)),
                    ToolItemUi("note", context.getString(R.string.ui_misc_tool_note), context.getString(R.string.ui_misc_tool_note_desc)),
                ),
            ),
            ToolGroupUi(
                id = "personal_data",
                title = context.getString(R.string.state_direct_access_to_personal_data_387d7b),
                tools = listOf(
                    ToolItemUi("personal_search", context.getString(R.string.ui_misc_tool_personal_search), context.getString(R.string.ui_misc_tool_personal_search_desc)),
                    ToolItemUi("personal_activity", context.getString(R.string.ui_misc_tool_personal_activity), context.getString(R.string.ui_misc_tool_personal_activity_desc)),
                    ToolItemUi("read_credentials", context.getString(R.string.ui_misc_tool_read_credentials), context.getString(R.string.ui_misc_tool_read_credentials_desc)),
                    ToolItemUi("read_personal_item", context.getString(R.string.ui_misc_tool_read_personal_item), context.getString(R.string.ui_misc_tool_read_personal_item_desc)),
                    ToolItemUi("summarize_bills", context.getString(R.string.ui_misc_tool_summarize_bills), context.getString(R.string.ui_misc_tool_summarize_bills_desc)),
                ),
            ),
            ToolGroupUi(
                id = "file_vision",
                title = context.getString(R.string.state_document_vision_6a65a7),
                tools = listOf(
                    ToolItemUi("read_image", context.getString(R.string.tool_ui_read_pictures_ae993b), context.getString(R.string.tool_ui_read_pictures_of_known_paths_and_hand_them_over__7f9569)),
                    ToolItemUi("show_image", context.getString(R.string.tool_ui_show_image), context.getString(R.string.tool_ui_show_image_description)),
                    ToolItemUi("generate_image", context.getString(R.string.tool_generate_image), context.getString(R.string.tool_generate_image_description)),
                ),
            ),
            ToolGroupUi(
                id = "memory",
                title = context.getString(R.string.state_memory_b55ff5),
                tools = listOf(
                    ToolItemUi("memory_get", context.getString(R.string.tool_ui_read_memory_979135), context.getString(R.string.tool_ui_paged_to_read_or_retrieve_long_term_memory_in_me_88afc4)),
                    ToolItemUi("memory_write", context.getString(R.string.tool_ui_organize_memory_2b08eb), context.getString(R.string.tool_ui_partially_update_append_or_clear_long_term_memor_c1bab6)),
                    ToolItemUi("character_memory_get", context.getString(R.string.ui_misc_tool_character_memory_get), context.getString(R.string.ui_misc_tool_character_memory_get_desc)),
                    ToolItemUi("character_memory_write", context.getString(R.string.ui_misc_tool_character_memory_write), context.getString(R.string.ui_misc_tool_character_memory_write_desc)),
                ),
            ),
            ToolGroupUi(
                id = "connectors",
                title = "连接器",
                tools = listOf(
                    ToolItemUi("github_search_repositories", "GitHub 检索仓库", "用已连接的 GitHub Token 检索仓库（只读）"),
                    ToolItemUi("github_list_my_repositories", "GitHub 我的仓库", "列出 Token 账号可访问的仓库（只读）"),
                    ToolItemUi("github_search_code", "GitHub 检索代码", "在 GitHub 上检索代码并返回文件路径（只读）"),
                    ToolItemUi("github_read_file", "GitHub 读文件", "读取仓库文件正文或目录条目（只读）"),
                    ToolItemUi("github_list_tree", "GitHub 文件树", "递归列出仓库文件结构（只读）"),
                    ToolItemUi("github_list_issues", "GitHub Issue 列表", "列出仓库 Issue（只读）"),
                    ToolItemUi("github_get_issue", "GitHub 读 Issue", "读取单个 Issue 正文与评论（只读）"),
                    ToolItemUi("github_write_file", "GitHub 写文件", "创建或更新仓库文件并提交（写，仅完全访问档）"),
                    ToolItemUi("github_delete_file", "GitHub 删文件", "删除仓库文件并提交（写，仅完全访问档）"),
                    ToolItemUi("github_create_branch", "GitHub 建分支", "在仓库创建新分支（写，仅完全访问档）"),
                    ToolItemUi("github_create_issue", "GitHub 建 Issue", "在仓库创建 Issue（写，仅完全访问档）"),
                    ToolItemUi("github_comment_issue", "GitHub 评论 Issue", "给 Issue 发表评论（写，仅完全访问档）"),
                    ToolItemUi("github_close_issue", "GitHub 关闭 Issue", "关闭 Issue，可附说明评论（写，仅完全访问档）"),
                ),
            ),
            ToolGroupUi(
                id = "ssh",
                title = "SSH 远程主机",
                tools = listOf(
                    ToolItemUi("ssh_hosts", "SSH 主机列表", "列出已保存的 SSH 主机与指纹信任状态（只读，不含凭据）"),
                    ToolItemUi("ssh_exec", "SSH 远程执行", "在已保存且指纹已信任的 SSH 主机上执行命令（仅完全访问档）"),
                    ToolItemUi("ssh_codex", "SSH 远程 Codex", "在已保存的 SSH 主机上运行远程 Codex CLI 执行开发任务（仅完全访问档）"),
                ),
            ),
            ToolGroupUi(
                id = "terminal",
                title = context.getString(R.string.state_terminal_and_files_ae7c54),
                tools = listOf(
                    ToolItemUi("terminal", context.getString(R.string.tool_ui_session_terminal_09c6e6), context.getString(R.string.tool_ui_user_root_shell_conversational_execution_and_asy_13c2ab)),
                    ToolItemUi("terminal_job", context.getString(R.string.tool_terminal_job), context.getString(R.string.tool_terminal_job_description)),
                    ToolItemUi("terminal_daemon", context.getString(R.string.tool_terminal_daemon), context.getString(R.string.tool_terminal_daemon_description)),
                    ToolItemUi("edit_file", context.getString(R.string.tool_edit_file), context.getString(R.string.tool_edit_file_description)),
                    ToolItemUi("stat_file", context.getString(R.string.tool_stat_file), context.getString(R.string.tool_stat_file_description)),
                    ToolItemUi("glob_files", context.getString(R.string.tool_glob_files), context.getString(R.string.tool_glob_files_description)),
                    ToolItemUi("grep_files", context.getString(R.string.tool_grep_files), context.getString(R.string.tool_grep_files_description)),
                    ToolItemUi("read_file", context.getString(R.string.tool_ui_read_file_dc995c), context.getString(R.string.tool_ui_read_the_contents_of_mobile_phone_files_bf3066)),
                    ToolItemUi("write_file", context.getString(R.string.tool_ui_write_file_e620fd), context.getString(R.string.tool_ui_write_or_overwrite_mobile_files_29fae4)),
                    ToolItemUi("list_directory", context.getString(R.string.tool_ui_list_directory_96e765), context.getString(R.string.tool_ui_list_directory_contents_feff30)),
                ),
            ),
        )
    )
