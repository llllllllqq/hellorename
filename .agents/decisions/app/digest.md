# 文件校验值（app/digest）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/digest"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 复制完成后对缓存文件做一次单 pass 回读，同时算 MD5/SHA-1/SHA-256

- **What**: `hashFile` 以 64 KiB 缓冲顺序读一遍，三个 `MessageDigest` 同步更新；结果 `FileChecksums` 存十六进制小写串，供界面逐行展示/一键复制。
- **Why**: 用户要与源文件对比校验值；单 pass 比分别读三次省 IO，且校验的是最终缓存文件（而不是源端读到的字节）。
- **Tradeoffs**: 大文件多一次完整读盘，期间发送/保存按钮禁用并显示进度。
- **Watch out**: 只在复制成功后的 IO 线程调用；回读对象必须与「当前文件名」绑定，改名/换代后要清空旧值。
- **Source**: 4328435

### D2: 取消返回 null、失败抛 IOException；调用方先判代际再决定删不删

- **What**: 连续读到 0 字节超过 `MAX_ZERO_READS` 视为 stalled 抛异常；`onProgress` 回调可取消（返回 null）。调用方在 `startCopy` 里以 `operations.isCurrent(generation)` 作为取消条件，失败时删文件并置 `status_hash_failed`，不展示半套值。
- **Why**: 半套哈希对用户没有意义；取消与失败语义分开，调用方才能区分「换会话了」和「文件坏了」。
- **Tradeoffs**: 大文件哈希失败就意味着已复制的副本被删、要重来。
- **Watch out**: 失败路径的删除必须用 `NonCancellable`/检查代际，别把新会话的文件删掉。
- **Source**: f2f61bc、4328435

### D3: 零读保护与取消回调都放在工具层，调用方不用重复实现

- **What**: `MAX_ZERO_READS = 100`、`BUFFER_SIZE = 64 * 1024` 属于 `FileDigestUtils`；`toHex` 负责小写与补零。
- **Why**: 不同 Provider 的「暂时读不到」与「EOF」要区分开；集中在工具层才能被 JVM 单测覆盖。
- **Tradeoffs**: 工具层不感知 Android，纯 `java.io`/`java.security`。
- **Watch out**: `FileDigestUtilsTest` 用固定向量（空文件、`abc`）钉住算法；改实现先确认这些向量仍成立。
- **Source**: 4328435
