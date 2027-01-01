# 项目协作要求

动画和交互以小米 15 / Android 16 的 120Hz 体验为性能目标。性能优先于材质复杂度，不能用模拟器功能测试、动画时长或肉眼观感宣称稳定 120Hz。

修改动画、布局、跟读绘制或玻璃材质前，阅读 [性能验收标准](docs/performance.md)。检查每帧重组、布局、绘制、分配及 GPU 过滤范围；保持手势可打断、减少动态效果和高对比度适配。

真机性能未测时明确记录“未验证”，不宣称零掉帧。不要为性能测试在开发电脑安装 Android SDK / Android Studio；编译继续在 GitHub Actions 完成。

日常打磨使用修订版本；只有核心变化才提升更大的版本号。

导入新课程提取「核心表达」（`expressions`）时：既收字面与语感有落差的地道惯用法/高频热梗（如 `sth. will be studied`、`just my two cents`、`sleep on it`），也保留虽基础但有助于训练口语直觉脱口而出的高频动词/搭配框架（如 `figure out`、`manage to do sth.`、`come up with`、`make sense`、`in case`）；过滤掉无语块价值的零散程度词、普通过渡词和纯概念名词（如 `pretty good`、`first of all`、`liquid glass`）。

导入新课程切分单句卡片（`groups`）时：以自然的一口气语块或单轮短句为准，单卡控制在约 5–13 词 / 1.5–3.8 秒（对标 Friends / Tower Bridge / 寻妈记节奏）；避免把两三句长对白或长复合句塞进同一个卡片造成跟读压力，优先在真实音频停顿谷点切开。
