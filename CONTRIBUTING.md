# 参与开发 / Contributing

欢迎提 issue 和 PR。这个模组是**纯客户端**的，所有改动都应该能在单人存档里复现。

## 环境

- JDK **17**（Forge 1.20.1 的要求）
- 不需要手动装 Gradle，仓库自带 wrapper（8.8）
- 第一次构建会联网下载 Minecraft、映射和 Forge userdev，大约 1GB，之后走缓存

```bash
./gradlew build          # 产物：build/libs/blockfinder-<version>.jar
./gradlew runClient      # 起一个开发客户端，模组已自动加载
./gradlew test           # 只跑单元测试
```

Windows 上用 `gradlew.bat`。

> 如果本机已经有一份 Gradle 用户目录（里边有 MC 缓存），可以设 `GRADLE_USER_HOME` 指过去，
> 省掉重复下载；再配合 `--offline` 可以完全离线构建。

## 目录

| 路径 | 内容 |
| --- | --- |
| `src/main/java/com/blockfinder/client/` | 事件、渲染、HUD、各界面 |
| `src/main/java/com/blockfinder/search/` | 区块扫描、过滤、匹配、拼音 |
| `src/main/java/com/blockfinder/guide/` | 手册文本与提示 |
| `src/main/java/com/blockfinder/util/` | 纯函数工具（有单测） |
| `src/main/resources/assets/blockfinder/lang/` | 中英文语言文件 |
| `src/test/java/` | JUnit 5 单测，`LangConsistencyTest` 会校验语言文件 key 一致 |

## 改代码时注意

1. **别在渲染路径里分配对象**。`HighlightRenderer` 每帧都跑，那里只允许复用缓存。
2. **扫描逻辑不要放到渲染帧里**。`SearchManager` 是增量扫描（每 tick 几个区块），保持这个模式。
3. **加新文案**：先写 `Tr.get("中文")`，再跑
   ```bash
   python tools/sync-lang.py
   ```
   它会扫描源码里的 `Tr.get()` 并重建 `en_us.json` / `zh_cn.json`，`LangConsistencyTest` 会检查一致性。
4. **换 MC 版本**：按 `PORTING.md` 的清单逐项核对，尤其是第 9.2 节列的版本敏感 API。
5. **不要引入服务端依赖**：模组声明了 `clientSideOnly=true`，任何服务端内容都会让它装不上服务器。

## PR

- 一个 PR 做一件事；涉及界面的改动请附一张截图。
- 提交前至少跑过 `./gradlew build`（它会跑测试）。
- 提交信息用 `type: 说明` 的形式，例如 `fix: 结果列表翻页越界`、`feat: 支持 #tag 语法`。

## 版本号

`gradle.properties` 里的 `mod_version` 是唯一版本源，`mods.toml` 用的是占位符。发版时改这一处即可。
