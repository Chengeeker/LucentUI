# 媒体浏览

## 图片

`GalleryItem(uri, description, hdr = false)`；`LucentGallery(items, start, sources, onDismiss, onSave)`。`sources` 是索引到 `GalleryOrigin` 的映射；调用方记录图像坐标、已解码位图及圆角，让真实源图飞入/飞回。`covered` 为true时隐藏源图像素，但不能移除其布局。
高级入口 `review.ReviewGallery` 接受 `GalleryMedia` 的尺寸、长图、动图与HDR标记。Demo使用本地生成图及Android官方Ultra HDR样片，Coil加载器是业务边界适配；不包含Review的Cookie、平台图像下载与Live照片后端。静态原图通过ImageView展示Coil解码的Bitmap，保留增益图；GIF继续使用Coil动画绘制。

顶栏为返回、居中页码、下载；没有上一版自行加入的分享按钮。页码黑45%底、16dp圆角、横14/竖6内边距。缩略条左右各留 12dp。常规高度 64dp，单格基础宽度为窗口短边扣除两侧留白后的 16%，基础宽度最多 64dp。短边不超过 600dp 时，横屏仅增加可见项。短边超过 600dp 后，单格宽高、图像留边和选框按 1 + (短边 − 600dp) / 400dp 等比放大。例如短边 800dp 时为 1.5 倍，1000dp 时为 2 倍。首尾各留出轨道宽度与单格宽度差值的一半，选中项居中并显示基础宽度为 2dp 的白色描边，未选中叠白 50%。拖动缩略条切换中心页。中间三分之一区域单击显隐控件，两侧单击退出。
Demo保存使用系统文件选择器，用户取消不产生成功提示。原图缩放、长图、GIF、重试、快速进出见模拟器验收记录。双击缩放只围绕变换后实际显示的图像区域；黑色留边或图片尚未解码时以视口中心为焦点。

混合媒体图库沿用 Lucent Player 的停稳规则。拖动缩略连廊、松手惯性或横滑主图时，经过的视频页只显示封面，缩略条及底部按钮沿用上一次停稳的媒体布局。主图与连廊都空闲、主图居中且同页持续约 120ms 后，才更新底部布局并按原规则自动播放停下来的视频。移动时原图按钮保留位置，暂停响应点击。

主图直接滑动保持 Pager 默认分页，每次最多切换一张。底部缩略连廊使用 `LazyRow` 和现有衰减预测，沿滑动方向选定居中的缩略图。停稳后复核滚动归属，再请求零偏移，覆盖尚未测量的旧分数请求。拖动时仍保留双向跟随。

## 普通视频

`LucentVideo` 使用调用方提供的 `VideoSource(label, uri)`，播放器控件沿用 ReviewVideoChrome；真实 Media3 实例管理暂停、跳转、倍速、方向和生命周期。Demo内置720p/480p独立H.264/AAC文件。
只有至少两个标签及地址均有效且不同的画质才展示画质按钮；单源保留倍速。更换源保持位置、播放状态和倍速。单击立即切换控件显示状态，双击仍播放/暂停；横拖定位、左亮度右音量、全屏。长按进入临时2倍速；按住向下移动至少48dp后松手锁定，再次长按向上移动至少48dp后松手恢复选择的速度。加速期间垂直移动由锁速手势独占，不会改亮度或音量。倍速与锁速/恢复提示分别计时，最多显示900ms；提早松手立即清除临时倍速提示。速度、亮度、音量和定位提示共用同一胶囊和位置：视频上方黑边空间达到144dp时放在黑边中水平居中，否则放在画面上方四分之一处水平居中。
平台URL解析、账号鉴权和下载接口由宿主提供。Review X / RealDrama 特殊播放器不作为普通播放器基准，目录中的剧集示例保持独立，不能称为两者的完整克隆。

## HDR badge (0.2.1)

The gallery uses the Review `PostContent.kt/HdrBadge` style: white regular text, 40% black background, 4dp corners, 10sp text/12sp line height with 6dp horizontal and 2dp vertical padding. The thumbnail strip uses 8sp/9sp with 3dp/1dp padding. `GalleryMedia.hdr` controls visibility; badges describe HDR images and thumbnail indices to accessibility services. This label does not assert hardware HDR playback. The same public `HdrBadge` also appears on feed and catalog images. Full still images use an ImageView without flattening the Bitmap or its gain map. HDR mode is enabled only for supported displays on API 34+, after the opening flight; leaving restores the previous window mode.


## 真实图片入口（0.2.1）

时间线第2张为“灯光 · HDR”；组件 → 图片浏览器包含7张图片：4张普通图、长图、GIF及HDR。所有图片都直接打开图库，不能将图片点击绑定到图片目录的普通页面路由。文章正文也使用同一入口。

可复用入口为 `GalleryThumbnail(media, origin, modifier, onClick)`：记录可见坐标、首帧Bitmap和圆角，飞行中只隐藏绘制，继续保留布局与点击。原始GIF首帧按最长边1024像素限制用于飞行；播放仍由Coil负责。接入示例见 `demo/.../GalleryHost.kt`、`ReviewScreens.kt`、`Patterns.kt`。GalleryHost位于整个页面栈和玻璃顶栏上方，以 `LocalGalleryOpenFrom` 接收图片列表、点击索引、来源映射，并将ReviewGallery作为同窗口覆盖层；有来源时不新建Dialog、不推入PageStack。无来源的独立调用仍可用Dialog兜底。

HDR样片来自[Android platform-samples](https://github.com/android/platform-samples/blob/main/samples/graphics/ultrahdr/src/main/assets/gainmaps/lamps.jpg)，Apache-2.0，文件未经重编码，SHA-256 `4691ba5c27cb92ce8a6b0c8d80ee83780f6cbce75a9805faf00409d54ab106e5`。Android15下以1/2/4采样解码均确认 `Bitmap.hasGainmap() == true`。依据[Android HDR显示文档](https://developer.android.com/media/grow/ultra-hdr/display)按能力切换窗口；旧设备展示SDR基础图，标签说明文件格式。截图与录屏不能证明HDR屏幕峰值亮度，实体显示仍待验收。

保存按原文件复制，包含HDR增益图，取消系统文件选择器不显示保存成功。图库关闭恢复系统栏显示及明暗图标。

## 播放控件定位与触感（0.2.3）

图库缩略图条以底部稳定安全区加32dp定位，轨道高64dp。底部连廊与主图使用同步分页状态：主图拖动时按当前页及分页偏移连续跟随；拖动连廊时则反向驱动主图。选中项居中，双方不互相争抢滚动。手动选择缩略图仍打开对应页面。

普通视频进度区高 16dp，轨迹高 4dp，与操作行相隔 4dp。竖屏未全屏时，进度条和操作行贴播放器底部，操作行下方留 4dp，并避开宿主尚未处理的系统导航栏区域。图库缩略条的停靠高度只测量控件本身，系统安全区由图库另行计入。全屏等待横向容器就绪后显示顶栏和操作行，边距取屏幕缺口的稳定安全区。退出恢复进入前的方向和系统栏状态。

播放、倍速、清晰度、全屏与选项点击走共用触感反馈，进度条每次点按或拖动开始只振动一次。关闭个性化中的触感时同时关闭播放器反馈。
