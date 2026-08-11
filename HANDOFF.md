# セッション引き継ぎメモ（2026-07-05 時点）

ローカルの Claude Code セッションからの引き継ぎ用。DESIGN.md の v1 実装が完了し、PR 作成済みの状態。

## 現在の状態

- **PR**: https://github.com/shgolf/anki-engine/pull/1 （`feature/v1-implementation` → `main`、未マージ）
- **テスト**: 22 件すべて通過（SM-2: 10 / パーサー: 8 / Testcontainers 統合: 4）
- **実 vault での動作確認は未実施**（PR の Test plan に未チェック項目として記載）

## 実装サマリ

DESIGN.md 10章の推奨順にコミットを分割:

| コミット | 内容 |
|---|---|
| step1 | Gradle 8.10.2 + Spring Boot 3.3.5、compose.yaml (PostgreSQL 16)、Flyway V1、JPA ドメイン |
| step2 | `Sm2Algorithm`（純粋関数）+ 単体テスト |
| step3 | `CardParser` / `VaultScanner`（frontmatter、Q/A 抽出、id 自動付与）+ 単体テスト |
| step4+5 | `SyncService`（冪等同期）、`ReviewService`、CLI 4 コマンド + 統合テスト |
| step6 | README |
| レビュー修正 | 下記「重要な判断」参照 |

## 設計書からの相違点

- **Java 25 → Java 17**（Mac 環境の Corretto 17 に合わせた）
- SnakeYAML は `SafeConstructor` 使用（YAML タグ経由の任意オブジェクト実体化を防止）
- Apple Silicon 対応のため `docker-java-transport-zerodep` を test 依存に追加

## 重要な判断・修正履歴

1. **`findByIdPrefix` の SQL バグ修正**: `LIKE :prefix%` は不正構文で review コマンドがクラッシュしていた → `LIKE :prefix || '%'` に修正、テスト追加済み
2. **SM-2 の interval 計算**: DESIGN 4.2 の `round(intervalDays × easeFactor)` を「更新**前**の EF」と解釈して実装。本家 SM-2 でも流派が分かれる点なので、更新後 EF の意図なら `Sm2Algorithm.java` の 1 行変更で戻せる（**ユーザー未確認の論点**）
3. **id 書き込み失敗時はカードをスキップ**: DB に入れると次回 sync で別 UUID が振られ重複カードになるため
4. **改行コード保持**: id 付与時に CRLF/LF を元ファイルに合わせる（DESIGN 2.5）
5. **統合テストの独立化**: `@BeforeEach` で DB クリーン + fixture を一時ディレクトリにコピー（classpath 汚染防止）

## ローカル環境メモ（Mac 側で作業を再開する場合）

- vault の場所: `~/obsidian-vault`（`anki/` ディレクトリは**まだ作成していない**）
- 実行前に必要: `export ANKI_VAULT_PATH=/Users/ishikawashouta/obsidian-vault`
- Testcontainers: `~/.testcontainers.properties` に `docker.host=unix:///var/run/docker.sock` + `ryuk.disabled=true` を設定済み
- **注意**: ローカル `main` に実装コミットが乗ったまま（origin/main は DESIGN.md のみ）。PR マージ後に `git checkout main && git pull --rebase origin main` で整合を取る。squash マージだとコンフリクトの可能性あり

## 次にやること（候補）

1. 実 vault に `anki/stats/` 等のカードを作成し、sync → today → review → stats の実機確認
2. PR #1 のレビューとマージ
3. マージ後、ローカル main の整合
4. （将来フェーズ）Slack 連携: GitHub Actions cron → 朝6時 JST 投稿（DESIGN 9章）
