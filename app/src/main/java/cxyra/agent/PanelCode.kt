/*
 * Cxyra —— Android 上的 AI Agent 客户端
 * Copyright (C) 2026 Timingyyds
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版
 * （或由你选择的任何更新版本）重新发布和/或修改它。
 *
 * 本程序按「希望它有用」的方式发布，但不提供任何担保，
 * 甚至不包含适销性或特定用途适用性的隐含担保。
 * 详见 GNU 通用公共许可证。
 *
 * 你应当已随本程序收到一份 GNU 通用公共许可证副本；
 * 如果没有，请见 <https://www.gnu.org/licenses/>。
 *
 * 重要：本程序的修改版本一旦对外发布（分发 APK、上架应用商店、
 * 提供下载、预装进设备等），必须同样以 GPLv3 公开其完整对应源码。
 * 详见 LICENSE 与 NOTICE.md。
 */

package cxyra.agent

// Syntax tokens captured verbatim from the original code panel.
data class PSpan(val t: String, val c: Int?)

val PanelCode: List<List<PSpan>> = listOf(
    listOf(PSpan("import", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("type", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("Metadata", 0xFF00BC7D.toInt()), PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("from", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"next\"", 0xFF737373.toInt()), PSpan(";", 0xFFA1A1A1.toInt())),
    listOf(PSpan("import", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("Link", 0xFF00BC7D.toInt()), PSpan(" ", null), PSpan("from", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"next/link\"", 0xFF737373.toInt()), PSpan(";", 0xFFA1A1A1.toInt())),
    listOf(PSpan("import", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("ComponentDetail", 0xFF00BC7D.toInt()), PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("from", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"@/components/application/docs/component-detail\"", 0xFF737373.toInt()), PSpan(";", 0xFFA1A1A1.toInt())),
    listOf(PSpan("import", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("DashboardShell", 0xFF00BC7D.toInt()), PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("from", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"@/components/application/dashboard/dashboard-shell\"", 0xFF737373.toInt()), PSpan(";", 0xFFA1A1A1.toInt())),
    listOf(PSpan("\n", null)),
    listOf(PSpan("export", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("const", 0xFF7CCF00.toInt()), PSpan(" metadata", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("Metadata", 0xFF00BC7D.toInt()), PSpan(" ", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt())),
    listOf(PSpan("  title", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"Home Dashboard Template — React + Tailwind (Pro)\"", 0xFF737373.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan("  description", null), PSpan(":", 0xFF7CCF00.toInt())),
    listOf(PSpan(" ", null), PSpan("\"Full admin dashboard template for React + Tailwind CSS — sidebar navigation, KPI cards, bar chart, and a customers data table. A BoardUI Pro template.\"", 0xFF737373.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan("}", 0xFFA1A1A1.toInt()), PSpan(";", 0xFFA1A1A1.toInt())),
    listOf(PSpan("\n", null)),
    listOf(PSpan("const", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("PREVIEW_CODE", 0xFF2B7FFF.toInt()), PSpan(" ", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("`", 0xFF737373.toInt()), PSpan("import { DashboardShell } from \"@/components/application/dashboard/dashboard-shell\";", 0xFF737373.toInt())),
    listOf(PSpan("\n", 0xFF737373.toInt())),
    listOf(PSpan("export default function DashboardPage() {", 0xFF737373.toInt())),
    listOf(PSpan("  // Full screen: floating sidebar, header, KPI cards,", 0xFF737373.toInt())),
    listOf(PSpan("  // earnings bar chart, and the customers data table.", 0xFF737373.toInt())),
    listOf(PSpan("  return <DashboardShell />;", 0xFF737373.toInt())),
    listOf(PSpan("}", 0xFF737373.toInt()), PSpan("`", 0xFF737373.toInt()), PSpan(";", 0xFFA1A1A1.toInt())),
    listOf(PSpan("\n", null)),
    listOf(PSpan("export", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("default", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("function", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("HomeDashboardDetail", 0xFF737373.toInt()), PSpan("(", 0xFFA1A1A1.toInt()), PSpan(")", 0xFFA1A1A1.toInt()), PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("return", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("(", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("<", 0xFF7CCF00.toInt()), PSpan("ComponentDetail", 0xFF00BC7D.toInt())),
    listOf(PSpan("      wide", null)),
    listOf(PSpan("      breadcrumb", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("{", 0xFFA1A1A1.toInt()), PSpan("[", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt()), PSpan(" label", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"Board UI\"", 0xFF737373.toInt()), PSpan(",", 0xFFA1A1A1.toInt()), PSpan(" href", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"/\"", 0xFF737373.toInt()), PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt()), PSpan(" label", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"Components\"", 0xFF737373.toInt()), PSpan(",", 0xFFA1A1A1.toInt()), PSpan(" href", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"/components\"", 0xFF737373.toInt()), PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt()), PSpan(" label", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"Home Dashboard\"", 0xFF737373.toInt()), PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("]", 0xFFA1A1A1.toInt()), PSpan("}", 0xFFA1A1A1.toInt())),
    listOf(PSpan("      title", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("\"Home Dashboard\"", 0xFF737373.toInt())),
    listOf(PSpan("      description", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("\"A complete admin dashboard screen — floating sidebar navigation, header with search and notifications, KPI stat cards, an earnings bar chart, and a customers data table.\"", 0xFF737373.toInt())),
    listOf(PSpan("      preview", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("{", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("<", 0xFFA1A1A1.toInt()), PSpan("div", 0xFF00BC7D.toInt()), PSpan(" ", 0xFF00BC7D.toInt()), PSpan("className", 0xFF737373.toInt()), PSpan("=", 0xFFA1A1A1.toInt()), PSpan("\"", 0xFFA1A1A1.toInt()), PSpan("h-[760px] w-full overflow-hidden rounded-2xl border border-border-button-default", 0xFF737373.toInt()), PSpan("\"", 0xFFA1A1A1.toInt()), PSpan(">", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("<", 0xFFA1A1A1.toInt()), PSpan("div", 0xFF00BC7D.toInt()), PSpan(" ", 0xFF00BC7D.toInt()), PSpan("className", 0xFF737373.toInt()), PSpan("=", 0xFFA1A1A1.toInt()), PSpan("\"", 0xFFA1A1A1.toInt()), PSpan("origin-top-left scale-[0.8] [width:125%]", 0xFF737373.toInt()), PSpan("\"", 0xFFA1A1A1.toInt()), PSpan(">", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("<", 0xFFA1A1A1.toInt()), PSpan("DashboardShell", 0xFF00BC7D.toInt()), PSpan(" ", 0xFF00BC7D.toInt()), PSpan("/>", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("</", 0xFFA1A1A1.toInt()), PSpan("div", 0xFF00BC7D.toInt()), PSpan(">", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("</", 0xFFA1A1A1.toInt()), PSpan("div", 0xFF00BC7D.toInt()), PSpan(">", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("}", 0xFFA1A1A1.toInt())),
    listOf(PSpan("      previewClassName", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("\"p-3 sm:p-4\"", 0xFF737373.toInt())),
    listOf(PSpan("      previewCode", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("{", 0xFFA1A1A1.toInt()), PSpan("PREVIEW_CODE", 0xFF2B7FFF.toInt()), PSpan("}", 0xFFA1A1A1.toInt())),
    listOf(PSpan("      sections", null), PSpan("=", 0xFF7CCF00.toInt()), PSpan("{", 0xFFA1A1A1.toInt()), PSpan("[", 0xFFA1A1A1.toInt())),
    listOf(PSpan(" ", null), PSpan("{", 0xFFA1A1A1.toInt())),
    listOf(PSpan("          id", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"full-template\"", 0xFF737373.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan("          title", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("\"Live template\"", 0xFF737373.toInt()), PSpan(",", 0xFFA1A1A1.toInt())),
    listOf(PSpan("          body", null), PSpan(":", 0xFF7CCF00.toInt()), PSpan(" ", null), PSpan("(", 0xFFA1A1A1.toInt())),
)
