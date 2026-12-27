# align

把一段音乐在一段视频的声音里找出来，再把两者混成一条音轨。

对齐的特征、各项证据和取舍规则来自 [Daozhu1007/RhythmAlign](https://github.com/Daozhu1007/RhythmAlign) v1.2.2，这里用 Kotlin 重写，经由非官方移植 [KevinXu07/RhythmAlign_Mobile](https://github.com/KevinXu07/RhythmAlign_Mobile)。和原作者无关，也没有得到原作者背书。

**这个模块不适用仓库根目录的 Apache License 2.0**，它沿用原项目的 [PolyForm Noncommercial License 1.0.0](LICENSE)，只能用于非商业用途。

单独成为一个模块，是为了让这条界线清楚：`shared` 只通过 `align`、`Sound`、`Soundtrack`、`decodeSound`、`writeVideo` 这几个入口用它，去掉它不影响其余功能。
