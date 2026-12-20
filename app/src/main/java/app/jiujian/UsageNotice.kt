package app.jiujian

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun UsageNotice(back: () -> Unit) {
    Header("使用风险与免责声明",back)
    Form {
        Section("责任限制")
        Text("久见按现状提供，不保证识别、提醒、分析或同步始终准确可用。在适用法律允许的最大范围内，作者和贡献者不承担因使用或无法使用本软件而产生的任何责任。")
        Section("尊重他人隐私")
        Text("仅记录有权处理的资料。导入聊天或名片、分享联系人或向外部服务提交内容前，请确认授权并删去无关信息。请勿用于跟踪、骚扰或未经允许的营销。")
        Section("AI 和第三方服务")
        Text("AI 可能误解事实或虚构他人意图。建议仅供参考，重要事项请自行核实。确认发送后，材料将交给你选择的模型服务。文字识别组件可能发送使用与性能指标，语音输入也可能联网。")
        Section("来电、拨号与提醒")
        Text("来电匹配可能出错。锁屏通知、悬浮窗或小组件可能被旁人看到。开启直接拨号后，点按号码可能立即呼出并产生费用。重要日期请另设提醒。")
        Section("备份与同步")
        Text("同步会传播修改和删除。卸载、清除应用数据或遗失口令可能导致资料永久丢失。换机前请验证人脉备份，并单独迁移谋士资料。")
        Section("开源许可")
        Text("久见 · Copyright © 2026 echo-ht\n项目采用 MIT 许可证。再分发请保留版权和许可声明。第三方组件适用各自条款。")
    }
}
