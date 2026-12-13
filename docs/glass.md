# 玻璃与背景采样

实现直接来自 Review：`FrostedBackdrop.kt`、`GlassNavigation.kt`、`BackdropNavigation.kt`、`NavigationGlassMaterial.kt`、`QweaNavigationView.kt` 与相关着色器。

## 采样契约

`BackdropHost.content` 包含不透明页面底色、正文、图片和全部评论；`overlay` 包含顶栏和导航。不能把采样者再录进自身来源层。每个页面有自己的宿主，局部示例也用局部宿主。背景透明会让磨砂后再次透出清晰原字，这是必须保留的历史回归项。

```kotlin
BackdropHost(overlay = { LucentHeader("阅读", onBack) }) {
    ArticleAndComments()
}
```

## 磨砂顶栏

默认 20dp 模糊、45% 表面色，顶部 95% 至透明保护渐变。整宽页面顶栏和筛选共用 `LucentHeaderSurface`，省去通栏底线。API31+ 使用 GraphicsLayer / BlurEffect；API26–30 使用 Review 的四分之一尺寸采样及三轮 box blur。旧系统仅在来源 revision 变化时重新模糊，非活动页面暂停采样。
磨砂顶栏独立于“液态玻璃”开关，关闭底栏液态玻璃不会取消顶栏模糊。

页面顶栏响应液态玻璃设置。API 33+ 使用 Kyant Backdrop，整宽直角玻璃保留模糊和折射，关闭方向性边缘高光。上下边缘在最多 24dp 内向内取样，同一行保持横坐标不变，避免四角出现对角接缝。圆角按钮和悬浮导航仍使用各自的透镜。经典玻璃使用 6dp 模糊与 70% 着色，通透磨砂使用 2dp 与 92%。普通深色使用页面底色 #1B1C20，纯黑使用 #000000。关闭液态玻璃或使用旧系统时走普通磨砂。56dp 标题区与状态栏安全区沿用标准顶栏。

## 吸顶筛选

`LucentStickyHeaderPage` 在列表位于正常位置时用页面底色绘制筛选，高度为 48dp。吸顶时将标题和筛选放在同一块玻璃上，滚回原位时恢复页面底色。LazyColumn 在对应位置调用 `lucentStickyTabs()` 保留空间，顶部内边距使用回调返回的高度。选择状态保存在调用方，分类栏只绘制选中指示线。Demo「搜索与消息」可输入「设置」后查看并滚动匹配结果。

## 液态玻璃

API33+ 沿用 Kyant Backdrop；旧版本沿用 QWEA GLES；`NavigationGlassChoice` 提供磨砂和通透选择，含真实动画预览。图库按钮也使用 Review 的48dp阻尼和锚定拉伸。
参数及 shader 以来源文件为准。0.1.0 自行增加的0.78底层与0.86透镜不透明度下限已移除，不能再当成 Review 标准。

模拟器截图只能验证布局及当前软件渲染结果。GLES资源释放、触感强度、真实GPU折射及持续帧耗时仍需要实体设备验证。

## 文章操作与评论排序

在同一页的 BackdropHost 内使用 LucentPostActionSheet 与 LucentPostDropdownMenu。Demo 时间线卡片和文章详情都可点「更多」，评论区可在最新和最早之间切换。两种菜单跟随液态玻璃设置，关闭时或没有背景层时使用实色，独立于是否展示悬浮底栏。

材质参考 Lucent Player，弹窗坐标和面板结构沿用 Review 的修正。经典玻璃使用 6dp 模糊和 56% 黑白底色，通透磨砂使用 2dp 模糊和 76% 底色。Android 13 起使用 24dp 透镜和 35% 高光。菜单与页面统一按屏幕坐标取样，面板的背景、拖柄、文字和底部留白一起移动，禁止把玻璃附到 ModalBottomSheet 外层。点击遮罩或返回关闭，菜单动作留给调用方。验证时检查独立窗口中的文字像素和实际点击。
