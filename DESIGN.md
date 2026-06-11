# anki-engine 設計書

Obsidian vault をマスターデータとする自作間隔反復(SRS)システム。
この設計書は実装者(Claude Code)向けの完全な仕様であり、会話の文脈なしで読めるように書かれている。

---

## 1. プロジェクト概要

### 目的
- Obsidian vault(GitHub: `shgolf/obsidian-vault`)内の Markdown ファイルをフラッシュカードとして取り込み、SM-2 アルゴリズムで復習スケジュールを管理する。
- v1 のゴールは **CLI で復習サイクルが回ること**。Slack 連携・Web UI は後続フェーズ(本書では設計方針のみ記載)。

### 利用者
- 単一ユーザー(開発者本人)。認証・マルチテナントは不要。

### 技術スタック
| 項目 | 選定 |
|---|---|
| 言語 | Java 25(Amazon Corretto) |
| フレームワーク | Spring Boot 3.x |
| ビルド | Gradle(Kotlin DSL) |
| DB | PostgreSQL 16(Docker Compose 経由) |
| マイグレーション | Flyway |
| Markdown 解析 | フロントマター: snakeyaml / 本文: 正規表現ベースの自前パース |
| テスト | JUnit 5 + Testcontainers(PostgreSQL) |

開発環境は Windows + WSL(Ubuntu)。vault のローカル clone パスは設定ファイルで指定できること(後述 7.1)。

---

## 2. カードフォーマット仕様(入力)

### 2.1 配置

vault 内の `anki/` ディレクトリ配下のみを走査対象とする。

```
<vault-root>/anki/
  ├── stats/                      # フォルダ名 = デッキ名
  │   ├── regression-ols-blue.md  # 1ファイル = 1カード
  │   └── testing-neyman-pearson.md
  └── russian/
      └── verbs-of-motion.md
```

- デッキはネスト不可(v1)。`anki/<deck>/<card>.md` の 2 階層固定。
- `anki/` 直下に置かれた `.md` はデッキ `default` として扱う。
- ファイル名は人間用の識別子であり、変更されてもカードの同一性には影響しない(同一性は frontmatter の `id` で判定)。

### 2.2 ファイル構造

```markdown
---
id: 8f3a2c1e-9b4d-4e6f-a1b2-c3d4e5f6a7b8
tags: [検定論, 頻出]
created: 2026-06-11
suspend: false
---

## Q

ネイマン・ピアソンの補題が保証するものは何か?

## A

単純帰無仮説 vs 単純対立仮説において、尤度比検定が**最強力検定**であることを保証する。

$$\frac{L(\theta_1)}{L(\theta_0)} > k$$
```

### 2.3 frontmatter フィールド

| フィールド | 型 | 必須 | 説明 |
|---|---|---|---|
| `id` | UUID 文字列 | △(後述) | カードの不変 ID |
| `tags` | 文字列配列 | 任意 | 分析用タグ。省略時は空配列 |
| `created` | 日付(YYYY-MM-DD) | 任意 | 参考情報。ロジックでは未使用 |
| `suspend` | boolean | 任意(既定 false) | true のカードは復習対象から除外(DB には保持) |

### 2.4 本文の解析ルール

- `## Q` 見出しから次の `## A` 見出しまでが質問、`## A` 以降ファイル末尾までが回答。
- 見出しレベルは `##` 固定。`# Q` や `### Q` は不正。
- Q/A の中身は Markdown のまま保存する(数式 `$$...$$` 含む)。レンダリングは UI 層の責務。
- 以下は**不正カード**として扱い、同期時に警告ログを出してスキップする(処理は止めない):
  - `## Q` または `## A` が存在しない/順序が逆
  - Q または A の本文が空
  - frontmatter が YAML として壊れている

### 2.5 id 自動付与

- `id` が無い(または空の)ファイルを発見した場合、パーサーが UUID v4 を生成して frontmatter に書き込み、**vault 側のファイルを書き換える**。
- 書き換えは frontmatter の `id` 行追加のみとし、本文・他フィールド・改行コードを変更しないこと。
- git commit/push は v1 ではツールの責務外(ユーザーが手動で commit する)。CLI 出力で「id を付与したファイル一覧」を必ず表示する。

---

## 3. DB スキーマ

Flyway マイグレーション `V1__init.sql` として実装する。

```sql
CREATE TABLE cards (
    id          UUID PRIMARY KEY,
    deck        TEXT NOT NULL,
    file_path   TEXT NOT NULL,          -- vault ルートからの相対パス
    question    TEXT NOT NULL,
    answer      TEXT NOT NULL,
    tags        TEXT[] NOT NULL DEFAULT '{}',
    suspended   BOOLEAN NOT NULL DEFAULT FALSE,
    archived    BOOLEAN NOT NULL DEFAULT FALSE,  -- vault から消えたカード
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE review_states (
    card_id           UUID PRIMARY KEY REFERENCES cards(id),
    repetition        INT NOT NULL DEFAULT 0,       -- 連続正解回数 n
    interval_days     INT NOT NULL DEFAULT 0,       -- 現在の間隔 I(n)
    ease_factor       NUMERIC(4,2) NOT NULL DEFAULT 2.50,
    next_review_date  DATE NOT NULL                  -- 初期値は登録日(即日復習)
);

CREATE TABLE review_logs (
    id           BIGSERIAL PRIMARY KEY,
    card_id      UUID NOT NULL REFERENCES cards(id),
    reviewed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    grade        INT NOT NULL CHECK (grade BETWEEN 0 AND 5),
    -- 復習直後の状態スナップショット(分析用)
    interval_days    INT NOT NULL,
    ease_factor      NUMERIC(4,2) NOT NULL,
    next_review_date DATE NOT NULL
);

CREATE INDEX idx_review_states_next ON review_states(next_review_date);
CREATE INDEX idx_review_logs_card ON review_logs(card_id);
```

設計意図:
- `review_states`(現在の状態)と `review_logs`(履歴)を分離する。logs は将来のダッシュボード(分野別正答率など)の分析素材。
- 物理削除はしない。vault から消えたカードは `archived = true`。

---

## 4. SM-2 アルゴリズム仕様

`srs` パッケージに **DB やファイル I/O に依存しない純粋関数**として実装すること(単体テストを書きやすくするため)。

### 4.1 入力と出力

```
入力: (repetition, intervalDays, easeFactor, grade)   grade ∈ {0..5}
出力: (repetition', intervalDays', easeFactor', nextReviewDate = today + intervalDays')
```

### 4.2 更新ルール

grade >= 3(正解)の場合:

```
repetition' = repetition + 1
intervalDays' =
    repetition' == 1 → 1
    repetition' == 2 → 6
    repetition' >= 3 → round(intervalDays × easeFactor)
```

grade <= 2(不正解)の場合:

```
repetition' = 0
intervalDays' = 1
```

ease factor は正誤に関わらず毎回更新:

```
EF' = EF + (0.1 - (5 - grade) × (0.08 + (5 - grade) × 0.02))
EF' < 1.3 のとき EF' = 1.3
```

### 4.3 v1 での簡略化

- 本家 Anki の learning steps / lapse 設定 / fuzz は実装しない。上記の素の SM-2 のみ。
- 同日の再復習(grade < 3 のカードをその日のうちにもう一度出す)は v1 では行わない。翌日に回す。
- タイムゾーンは `Asia/Tokyo` 固定。「今日」の判定はすべて JST。

### 4.4 grade の意味(CLI ヘルプにも記載すること)

| grade | 意味 |
|---|---|
| 5 | 完璧に即答 |
| 4 | 正解、少し考えた |
| 3 | 正解、かなり苦労した |
| 2 | 不正解、答えを見れば思い出せた |
| 1 | 不正解、見覚えはある |
| 0 | 完全に忘れていた |

将来 Slack 連携でリアクション 3 択(⭕/🔺/❌)にマップする予定: ⭕→5, 🔺→3, ❌→1。

---

## 5. 同期ロジック(sync)

1. 設定された vault パス配下の `anki/**/*.md` を走査し、全カードをパースする。
2. id 未付与のファイルには id を付与してファイルを書き換える(2.5 参照)。
3. DB と突き合わせる:
   - **新規 id** → `cards` に INSERT、`review_states` を初期化(`next_review_date = 今日`)
   - **既存 id** → `question` / `answer` / `tags` / `deck` / `file_path` / `suspended` のいずれかが変わっていれば UPDATE(`updated_at` 更新)。**復習状態は変更しない**
   - **DB にあるが vault に無い id** → `archived = true`(復習対象外)。再出現したら `archived = false` に戻す
4. 結果サマリを標準出力に表示: 新規 n 件 / 更新 n 件 / アーカイブ n 件 / id 付与 n 件 / 不正カード n 件(ファイルパス付き)

同期は冪等であること(同じ vault 状態で 2 回実行しても 2 回目は変更 0 件)。

---

## 6. CLI 仕様(v1 のゴール)

Spring Boot の `ApplicationRunner` ないし picocli 等で実装。コマンド体系:

```
./gradlew bootRun --args="sync"
./gradlew bootRun --args="today [--deck stats]"
./gradlew bootRun --args="review <card-id> <grade>"
./gradlew bootRun --args="stats"
```

| コマンド | 動作 |
|---|---|
| `sync` | 5 章の同期処理を実行 |
| `today` | `next_review_date <= 今日` かつ `suspended = false` かつ `archived = false` のカードを一覧表示(id 短縮形 8 桁、デッキ、Q の先頭 60 文字)。`--deck` で絞り込み |
| `review` | 指定カードに grade を記録し SM-2 を適用。実行後に「次回復習日」を表示。card-id は短縮形 8 桁を受け付ける(曖昧なら エラー) |
| `stats` | デッキ別に: 総カード数 / 今日の復習対象数 / 直近 7 日の正答率(grade>=3 を正解とする) |

---

## 7. 設定・リポジトリ構成

### 7.1 設定(application.yaml)

```yaml
anki:
  vault-path: /home/spica0919/obsidian-vault   # 環境変数 ANKI_VAULT_PATH で上書き可
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/anki
    username: anki
    password: anki
```

### 7.2 リポジトリ構成

リポジトリ名: `anki-engine`(kakeibo-webapp とは別リポジトリ)

```
anki-engine/
  ├── src/main/java/dev/shgolf/anki/
  │   ├── parser/      # vault 走査、frontmatter/本文解析、id 付与
  │   ├── srs/         # SM-2(純粋ロジック、Spring 非依存)
  │   ├── domain/      # Card, ReviewState, ReviewLog
  │   ├── repository/  # Spring Data JDBC または JPA
  │   ├── service/     # SyncService, ReviewService
  │   └── cli/         # コマンドディスパッチ
  ├── src/main/resources/db/migration/V1__init.sql
  ├── src/test/java/...
  ├── compose.yaml     # PostgreSQL 16
  ├── build.gradle.kts
  └── README.md        # セットアップ手順と grade 早見表
```

### 7.3 compose.yaml

PostgreSQL 16、ポート 5432、ボリューム永続化あり。kakeibo-webapp の PostgreSQL とポート衝突する場合に備え、ポートは環境変数で変更可能にする(既定 5432)。

---

## 8. テスト要件

最低限、以下を自動テストでカバーすること:

1. **SM-2 単体テスト**: 代表ケース(初回正解→1日、2回目→6日、3回目以降の EF 乗算、不正解でリセット、EF 下限 1.3)
2. **パーサー単体テスト**: 正常カード / id 無し→付与 / `## A` 欠落→スキップ / suspend / 数式を含む本文がそのまま保持されること
3. **同期の冪等性**: 同一 vault フィクスチャで 2 回 sync → 2 回目は変更 0 件(Testcontainers)
4. **アーカイブ往復**: ファイル削除→archived、復活→unarchived

---

## 9. 将来フェーズ(v1 では実装しない・設計だけ壊さないこと)

- **フェーズ②(Slack)**: GitHub Actions cron が朝 6 時(JST)に当日カードを Slack チャンネルへ投稿(Q のみ、A はスレッド返信)。夜のジョブがリアクション(⭕/🔺/❌)を集計して review を実行。常駐サーバーは持たない。
- **フェーズ③(Web UI)**: React + TypeScript + Vite + shadcn/ui。復習画面と、タグ/デッキ別の正答率ダッシュボード(`review_logs` を集計)。数式は KaTeX で描画。
- 上記のため、`ReviewService` は「card_id と grade を受け取って状態を更新する」インターフェースを CLI から分離しておくこと(Slack/Web から同じサービスを呼ぶ)。

---

## 10. 実装の進め方(推奨順)

1. リポジトリ初期化、compose.yaml、Flyway V1、ドメインクラス
2. SM-2 実装+単体テスト
3. パーサー実装+単体テスト(vault フィクスチャは `src/test/resources/vault-fixture/` に置く)
4. SyncService + sync コマンド
5. today / review / stats コマンド
6. README(セットアップ、コマンド一覧、grade 早見表、カードフォーマット仕様の要約)

各ステップでテストが通る状態を保ち、コミットを分けること。
