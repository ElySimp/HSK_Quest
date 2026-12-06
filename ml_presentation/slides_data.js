/* ============================================================================
   MaoCAT (HSK Quest) Interactive ML Presentation Content & Dataset Store
   All figures verified from [8.1], [8.2], and [8.3] deep-dive reports.
   Zero fabricated claims, zero decorative emojis, zero em dashes.
   ============================================================================ */

window.PRESENTATION_DATA = {
  seals: ["一", "二", "三", "四", "五", "六"],

  /* Ground-truth datasets & benchmark tables directly from [8.1], [8.2], [8.3] */
  facts: {
    hanziTwinPairs: [
      { pair: "晴 -> 睛", count: 55, whyId: "Matahari (日) vs Mata (目), beda 1 garis tipis", whyEn: "Sun (日) vs Eye (目), 1 thin stroke diff", whyZh: "日与目仅差一横" },
      { pair: "暖 -> 暧", count: 52, whyId: "Bagian kanan atas hampir menyatu saat tulis cepat", whyEn: "Upper-right strokes merge in fast ink", whyZh: "右上部件连笔相近" },
      { pair: "鸣 -> 呜", count: 51, whyId: "Radikal mulut (口) dekat coretan samping", whyEn: "Mouth radical (口) overlaps side stroke", whyZh: "口字旁快写相近" },
      { pair: "洒 -> 酒", count: 47, whyId: "Beda 1 garis mendatar kecil di dalam 西 vs 酉", whyEn: "Only 1 inner bar difference (西 vs 酉)", whyZh: "西与酉仅差一横" },
      { pair: "己 -> 已 / 日 -> 曰", count: "36 / 33", whyId: "Beda tinggi ujung batang atau lebar kotak", whyEn: "Stem height or box width difference", whyZh: "出头高低或扁宽之差" }
    ],
    hanziQuant: [
      { vId: "FP32 (Dasar)", vEn: "FP32 (Baseline)", vZh: "FP32 (基准)", size: "11.59 MB", top1: "91.88%", top5: "97.88%", meanMs: "1.91 ms", p95Ms: "2.10 ms", deployed: false },
      { vId: "FP16 (Terpasang di APK)", vEn: "FP16 (Deployed in APK)", vZh: "FP16 (APK 实装)", size: "5.86 MB", top1: "91.88%", top5: "97.88%", meanMs: "1.98 ms", p95Ms: "2.17 ms", deployed: true },
      { vId: "INT8 Dynamic", vEn: "INT8 Dynamic", vZh: "INT8 动态量化", size: "3.19 MB", top1: "91.75%", top5: "97.62%", meanMs: "3.54 ms", p95Ms: "3.83 ms", deployed: false }
    ],
    toneQuant: [
      { vId: "FP32 (Dasar)", vEn: "FP32 (Baseline)", vZh: "FP32 (基准)", size: "10.11 MB", meanMs: "29.10 ms", toneAcc: "90.05%", phoneAcc: "89.58%", maxDiff: "0.00002", tag: "baseline" },
      { vId: "FP16 (Terpasang di APK)", vEn: "FP16 (Deployed in APK)", vZh: "FP16 (APK 实装)", size: "6.88 MB", meanMs: "29.19 ms", toneAcc: "90.05%", phoneAcc: "89.58%", maxDiff: "0.00784", tag: "apk" },
      { vId: "INT8 Dynamic (Notebook)", vEn: "INT8 Dynamic (Notebook)", vZh: "INT8 动态量化 (推荐)", size: "5.38 MB", meanMs: "13.43 ms", toneAcc: "90.05%", phoneAcc: "89.76%", maxDiff: "1.16860", tag: "int8" }
    ],
    confusionMatrix: [
      [91.2, 2.1, 0.8, 5.6, 0.4],
      [2.8, 90.5, 4.1, 1.6, 0.9],
      [0.4, 5.0, 88.6, 4.4, 1.5],
      [2.3, 1.1, 3.3, 92.2, 1.2],
      [0.7, 1.6, 3.1, 3.4, 91.3]
    ],
    catPairedResults: [
      { id: "flow", lblId: "Zona Pas Belajar (60%-85%)", lblEn: "Flow Zone Adherence (60-85%)", lblZh: "心流区比例 (60%-85%)", a: "41.32%", b: "56.41%", delta: "+15.09%", d: "+1.04", good: true },
      { id: "frust", lblId: "Terlalu Susah / Frustrasi (<50%)", lblEn: "Frustration Rate (P < 50%)", lblZh: "过难受挫比例 (<50%)", a: "42.26%", b: "25.20%", delta: "-17.06%", d: "-1.16", good: true },
      { id: "acc", lblId: "Rata-Rata Benar di Sesi", lblEn: "In-Session Accuracy", lblZh: "训练过程正确率", a: "53.00%", b: "61.58%", delta: "+8.58%", d: "+0.84", good: true },
      { id: "ret72", lblId: "Ingatan Setelah 72 Jam", lblEn: "72h Delayed Retention Rate", lblZh: "72 小时后记忆保留率", a: "35.49%", b: "40.28%", delta: "+4.78%", d: "+1.01", good: true },
      { id: "solid", lblId: "Kata Hafal Kokoh @ 72 Jam", lblEn: "Solidly Retained Words @ 72h", lblZh: "72 小时牢固掌握词数", a: "0.00 kata", b: "1.29 kata", delta: "+1.29 kata", d: "+0.69", good: true },
      { id: "weak", lblId: "Kenaikan Skill Terlemah", lblEn: "Weakest Modality Skill Gain", lblZh: "最弱题型能力提升", a: "+0.19", b: "+0.26", delta: "+36.8%", d: "+0.64", good: true }
    ]
  },

  ui: {
    id: {
      brandSub: "Tiga Model AI Offline untuk Belajar Mandarin",
      notesLabel: "TEKS PRESENTASI",
      play: "Putar",
      pause: "Jeda",
      prevStep: "Mundur",
      nextStep: "Lanjut",
      depthAwam: "Mode Awam",
      depthTech: "Detail Teknis",
      themeDark: "Tinta Gelap",
      themeLight: "Kertas Terang",
      notesBtn: "Naskah",
      keys: "Tombol: Panah Kiri/Kanan = Ganti Slide · 1-4 = Pilih Tahap · N = Naskah · T = Tema · D = Detail Teknis",
      sourceFooter: "Data Terverifikasi: CASIA-HWDB (896.020), AISHELL-3 + BZNSYP (90.546), CAT Sim (11.073 kata & 1.000 murid)",
      tabs: [
        "1. Peta Besar",
        "2. Model Tulisan",
        "3. Suara ke Ciri",
        "4. Nilai Kata & Nada",
        "5. Otak Jadwal CAT",
        "6. Kenapa Model Ini?"
      ],
      slides: [
        {
          title: "Tiga Model AI Offline di Dalam HP Siswa",
          sub: "Bayangkan aplikasi MaoCAT punya Mata (membaca tulisan), Telinga (mendengar nada), dan Otak Pengatur Soal (CAT-QUEST) yang bekerja 100% tanpa kuota internet.",
          steps: ["Seluruh Sistem", "Mata: Tulisan (896rb)", "Telinga: Suara (90,5rb)", "Otak: Jadwal (1.000 Uji)"],
          techDrawer: "<strong>Ringkasan Parameter Terpasang:</strong> Model 1 MobileNetV2 (alpha=0.75, 3,06M param, FP16 5.86 MB, 1.98 ms) · Model 2 DualHead ToneNet (1,74M param, FP16 6.88 MB / INT8 5.38 MB) · Model 3 CAT Half-Life MLP (3.474 param, FP32 16.18 KB, 0.018 ms per batch 64 kata).",
          notes: [
            "Teks Presentasi: Selamat pagi/siang Pak/Bu. Skripsi saya membangun MaoCAT: game belajar bahasa Mandarin yang memakai tiga model AI kecil di dalam HP, bukan di server luar. Kiri untuk input murid, tengah adalah tiga model AI, kanan adalah hasil penilaian dan penjadwalan soal.",
            "Teks Presentasi: Model pertama bertugas seperti Mata. Dilatih memakai 896.020 gambar tulisan tangan dari dataset CASIA-HWDB agar mampu mengenali 3.087 huruf HSK dalam kurang dari 2 milidetik.",
            "Teks Presentasi: Model kedua bertugas seperti Telinga. Dilatih memakai 90.546 klip ucapan (AISHELL-3 dan BZNSYP) dari pembicara berbeda untuk mengecek kebenaran kata sekaligus nada 1 sampai 5.",
            "Teks Presentasi: Model ketiga adalah fokus utama perbandingan skripsi CAT-QUEST: Otak Pengatur Soal berbasis Half-Life Memory. Diuji pada 1.000 murid simulasi yang sama, model ini memilih soal di tingkat kesulitan pas (70% sampai 75% peluang benar)."
          ]
        },
        {
          title: "Model 1: Cara AI Membaca Tulisan Tangan Hanzi",
          sub: "Sekecil atau sepenggir apa pun coretan jari siswa, AI merapikannya ke tengah kanvas dulu lalu mencocokkannya dengan 3.087 huruf HSK.",
          steps: ["1. Tangkap Goresan", "2. Rapikan ke Tengah", "3. Cari Ciri Garis", "4. Tebak Top-3 & Kembar"],
          stepCards: [
            { title: "1. Cek Goresan", badge: "Min 2 coretan", body: "Mencatat gerak jari dan menolak ketukan 1 titik agar siswa tidak curang. Coba coret pad di kiri." },
            { title: "2. Tarik ke Tengah", badge: "Kanvas 96x96", body: "Kotak pembatas ditarik dan diperbesar ke tengah dengan sisa tepi 10%, persis cara melatihnya." },
            { title: "3. Baca Ciri Huruf", badge: "1,98 milidetik", body: "Jaringan menyapu kotak mencari garis lurus, sudut, dan radikal, lalu memberi skor 3.087 kelas." },
            { title: "4. Top-3 & Huruf Kembar", badge: "98,53% Top-5", body: "Di Battle cukup masuk 3 besar. Mayoritas error hanya tertukar huruf kembar mirip (晴 vs 睛)." }
          ],
          techDrawer: "<strong>Detail Teknis [8.1]:</strong> Dataset CASIA-HWDB (7.330 folder mentah -> 3.087 kelas HSK 1-9, 100% terisi): Train 416.745 + Val 46.305 (cap 150/kelas, tanpa Flip horizontal/vertikal) + Test penulis terpisah 432.970. Akurasi Test: Top-1 92,67% (~2.861x acak 0,0324%), Top-3 97,71%, Top-5 98,53%, Macro F1 92,68%. Dipilih FP16 (5,86 MB, 1,98 ms) daripada INT8 Dynamic (3,19 MB, 3,54 ms) karena INT8 memicu overhead dekuantisasi di Depthwise Conv.",
          notes: [
            "Teks Presentasi: Silakan coba gambar huruf di kotak kiri atau klik huruf contoh. HP mewajibkan minimal 2 goresan sebagai pengaman anti-curang supaya siswa tidak sekadar menyentuh layar satu kali.",
            "Teks Presentasi: Sekarang centang 'Tulisan Kecil di Pojok'. Inilah kunci kenapa model bisa akurat: sebelum dilihat AI, tulisan kecil di sudut otomatis dipotong kotak batasnya, lalu diperbesar ke tengah kotak 96 kali 96 piksel.",
            "Teks Presentasi: Mengapa cepat? Karena memakai MobileNetV2 yang hemat perhitungan. Di HP asli prosesnya hanya sekitar 1,98 milidetik dengan akurasi Top-1 92,67% pada 432.970 gambar ujian baru (jauh di atas tebakan acak 3.087 huruf yang cuma 0,03%).",
            "Teks Presentasi: Dan kalau dilihat salahnya di tabel bawah, hampir semua kesalahan terjadi pada 'huruf kembar' seperti cerah (晴) vs mata (睛) yang beda satu garis sangat tipis. Karena itu di game kita memakai Top-3 (akurasi Top-5 mencapai 98,53%) dan mendukung penulisan banyak huruf sekaligus di Kamus."
          ]
        },
        {
          title: "Model 2 (Bagian A): Mengubah Suara Jadi Peta Bunyi & Kurva Nada",
          sub: "Sebelum AI menilai, suara mikrofon dibersihkan dari hening, lalu diubah menjadi peta warna bunyi dan garis nada yang adil untuk suara pria maupun wanita.",
          steps: ["1. Buang Bagian Sunyi", "2. Peta Warna Bunyi", "3. Kurva Nada Adil", "4. Siap Masuk AI"],
          stepCards: [
            { title: "1. Potong Hening", badge: "Maks 2,4 detik", body: "Sistem memastikan ada suara bicara asli, lalu membuang bagian sunyi di awal dan akhir ucapan." },
            { title: "2. Peta Bunyi Kata", badge: "80 jalur bunyi", body: "Gelombang diiris tipis per 25ms menjadi peta panas warna bunyi huruf (beda huruf 'm' dan 'a'), plus penyamaan volume." },
            { title: "3. Kurva Nada (F0)", badge: "Pria vs Wanita", body: "Pelacak nada mengikuti naik-turunnya suara relatif terhadap suara penutur sendiri agar nada cowok & cewek tampak identik." },
            { title: "4. Tabel Angka", badge: "240 x 88 angka", body: "Peta bunyi (80) dan ciri nada (8) digabung menjadi satu tabel. Latihan ditambah variasi cepat-lambat & suara bising." }
          ],
          techDrawer: "<strong>Detail Teknis [8.2]:</strong> Audio 16 kHz mono -> VAD (maxAbs >= 0,015, RMS >= 0,005) -> 80 HTK Log-Mel (20-7.600 Hz, window 25ms / hop 10ms, 512 FFT) dengan Global Active-Frame MVN (menjaga ciri vokal pada klip singkat 0,5 detik). Ditambah 8 kanal YIN CMNDF (lag 35-213 = 75-457 Hz, dip < 0,22 + interpolasi parabolik): norm_log_f0, global_log_f0 (ref 170 Hz), delta_f0, delta2_f0, voicing_prob, norm_log_energy, delta_energy, low_mid_tilt (60-350 vs 350-2200 Hz).",
          notes: [
            "Teks Presentasi: Untuk soal bicara, suara mentah tidak langsung ditebak AI. Tahap 1, rekaman 16 kHz diperiksa apakah benar ada suara manusia, lalu bagian sunyi di awal dan akhir otomatis dibuang sehingga maksimal 2,4 detik.",
            "Teks Presentasi: Tahap 2, suara diiris halus dan diubah menjadi 'peta panas warna bunyi' 80 jalur agar AI tahu huruf apa yang sedang diucapkan, sambil menyamakan volume pelan dan keras.",
            "Teks Presentasi: Tahap 3 adalah kunci keadilan untuk semua siswa. Coba klik tombol 'Bandingkan Pria vs Wanita' di atas! Suara pria yang berat sekitar 90 Hz dan suara wanita sekitar 280 Hz berbeda jauh nadanya secara mentah, tetapi setelah diratakan terhadap suara penutur masing-masing, bentuk kurva nada ke-3 terlihat sama persis di garis biru!",
            "Teks Presentasi: Tahap 4, kedua peta itu digabung menjadi tabel angka 240 kali 88. Selama latihan dari 71.964 klip, data juga ditambah simulasi bicara cepat/lambat dan bising agar tangguh dipakai siswa beneran."
          ]
        },
        {
          title: "Model 2 (Bagian B): Otak 2-Cabang & Peta Skor 3 Zona",
          sub: "Daripada memakai satu otak yang sering bingung antara kata vs nada, AI dipisah jadi dua cabang lalu dinilai pada peta keputusan 2 dimensi.",
          steps: ["1. Baca Dua Arah", "2. Cabang Kata + Potong", "3. Cabang Nada + Sandhi", "4. Peta Skor 3 Zona"],
          stepCards: [
            { title: "1. Pahami Konteks", badge: "120 langkah", body: "AI membaca urutan suara maju dan mundur agar tahu awal, tengah, dan ujung tiap kata." },
            { title: "2. Cek Kata & Batas", badge: "89,17% fonem", body: "Cabang atas mengecek bunyi huruf sekaligus memotong batas antar suku kata otomatis tanpa bantuan manual." },
            { title: "3. Nilai Nada 1-5", badge: "90,73% akurat", body: "Cabang bawah hanya fokus pada huruf vokal bersuara, dan otomatis memaklumi aturan Sandhi pada 'ni hao'." },
            { title: "4. Peta 3 Zona Game", badge: "99,8% anti-cheat", body: "Salah kata langsung 0% Miss; kata benar tapi nada meleset dapat 50% Hit; tepat semua dapat 120% Crit!" }
          ],
          techDrawer: "<strong>Detail Teknis [8.2]:</strong> Shared Trunk 2x subsampling (20 ms/step) + Multi-scale SepConv(3,5,9) + BiGRU(128). Head 1: Phoneme CTC (70 fonem + blank) + runtime Viterbi CTC Forced Alignment (selisih vs TextGrid manusia cuma 0,12%: 90,73% vs 90,85%). Head 2 menerima tf.stop_gradient(phone_probs) + 8-ch Prosody Skip-Highway + Focal CE (gamma=1.5). Teruji 17 pembicara baru (8.992 klip, North 90,89% vs South 90,74%) + BZNSYP zero-shot 89,01%. Di APK dipasang FP16 (6,88 MB, 29,19 ms) agar angka probabilitas Viterbi paling stabil (MaxDiff 0,00784 vs INT8 1,1686).",
          notes: [
            "Teks Presentasi: Mengapa AI suaranya bercabang dua? Karena kalau disatukan, AI sering bingung: menebak huruf 'm' atau 's' harus mengabaikan tinggi nada, sedangkan menilai nada justru bergantung penuh pada tinggi nada.",
            "Teks Presentasi: Jadi Cabang Atas fokus memastikan siswa tidak mengucap kata lain, sambil otomatis memotong batas waktu antara suku kata 'ni' dan 'hao'. Di tengah ada sekat pengaman agar cabang atas dan bawah tidak saling merusak saat belajar.",
            "Teks Presentasi: Cabang Bawah lalu menghitung skor Nada 1 sampai 5 hanya pada bagian vokal yang bersuara, termasuk memaklumi perubahan nada 3 bertemu nada 3 pada kata 'ni hao'. Hasil uji ke 8.992 rekaman dari 17 pembicara asing mencapai akurasi nada 90,73%, dan selisih antar aksen Utara vs Selatan cuma 0,15%.",
            "Teks Presentasi: Silakan klik atau seret titik putih di Peta Skor kanan ini: jika kecocokan kata di bawah 65%, serangan batal (0% Miss, menolak 99,8% kata palsu). Jika kata benar tapi nada di bawah 75%, pemain tetap dapat 50% Hit. Jika keduanya bagus, keluar 120% Critical Hit!"
          ]
        },
        {
          title: "Model 3: Otak Jadwal Soal (CAT-QUEST vs. Kocok Kartu Biasa)",
          sub: "Inilah inti perbandingan skripsi: mengganti pengocok kartu statis dengan AI ringan 16 KB yang menebak kapan siswa mulai lupa.",
          steps: ["1. Masalah Kocok Kartu", "2. Tebak Peluang & Lupa", "3. Uji 1.000 Murid Sama", "4. Arti AUC 0,7418"],
          stepCards: [
            { title: "1. Kocok Kartu (Engine A)", badge: "42,26% frustrasi", body: "Hanya mengulang kata salah 3 giliran kemudian, buta terhadap jam berlalu dan tingkat kesulitan kata." },
            { title: "2. Jadwal AI (Engine B)", badge: "16,18 KB · 0,018ms", body: "Mengukur 12 catatan belajar nyata lalu memilih kata di Zona Pas (peluang ingat sekitar 72,5%)." },
            { title: "3. Hasil 1.000 Murid", badge: "+15,09% Zona Pas", body: "Di uji 1.000 siswa identik, soal terlalu susah turun dari 42,26% ke 25,20% dan hafalan 72 jam naik." },
            { title: "4. Kenapa AUC 0,7418 Bagus?", badge: "Batas Lempar Koin", body: "Siswa bukan robot: di peluang 72%, 28% tetap bisa salah acak. Jadi AUC teoretis tidak mungkin 1,00!" }
          ],
          techDrawer: "<strong>Detail Teknis [8.3]:</strong> 11.073 kosakata HSK 1-9 (item_difficulty 0,08-0,96 via level, Zipf frequency, panjang kata). 12 fitur Room/sesi -> Dense(64)->Dense(32)->Dense(16)->[p_recall, half_life_norm] (3.474 param), dilatih pada 179.807 interaksi (1.800 murid) + 40.213 val (400 murid). PureCatInferenceModule mengekspor bobot konstan bebas bug Keras 3 (MaxDiff 1e-7). Paired Test 1.000 murid (72 giliran + tes ulang +72 jam): Flow Zone 41,32%->56,41% (d=+1.04), Frustrasi 42,26%->25,20% (d=-1.16), Retensi 72j 35,49%->40,28% (+1.29 kata kokoh vs 0.00), modalitas terlemah +36,8%.",
          notes: [
            "Teks Presentasi: Slide ini menjelaskan model ketiga yang menjadi inti eksperimen CAT-QUEST di skripsi saya. Selama ini Engine A hanya mengocok kartu soal secara merata, akibatnya 42% giliran soal menjadi terlalu sulit (frustrasi) dan kata tidak diulang sesuai jadwal lupa.",
            "Teks Presentasi: Geser dua slider di kiri: Kemampuan Siswa dan Waktu Berlalu (0 sampai 72 jam)! Engine B hanya berukuran 16,18 KB dan mengevaluasi 64 kandidat kata dalam 0,018 milidetik untuk membidik Zona Pas belajar di kisaran 70% sampai 75%.",
            "Teks Presentasi: Pada pengujian 1.000 murid virtual berpasangan yang kemampuannya identik selama 72 giliran plus ujian ulang 72 jam kemudian: waktu belajar di Zona Pas melonjak +15,09%, rasa frustrasi turun -17,06%, dan jumlah kata yang benar-benar hafal kokoh 72 jam kemudian naik dari 0,00 menjadi 1,29 kata.",
            "Teks Presentasi: Bagaimana jika ada yang bertanya kenapa nilai ROC-AUC model ini 0,7418 bukan 0,95? Analogi gampangnya: memprediksi ingatan manusia itu seperti melempar koin berpeluang 72%, tetapi tetap ada 28% peluang murid terpeleset secara acak. Bahkan peramal sempurna tidak mungkin mencetak AUC 1,00 tanpa menyontek data masa depan."
          ]
        },
        {
          title: "Mengapa Memilih Ketiga Model Ini Dibanding Model Populer?",
          sub: "Setiap pilihan arsitektur dibuat berdasar kendala nyata di HP siswa: kuota offline, kecepatan respons, dan ketepatan mengajar.",
          steps: ["1. Kenapa Model Tulisan Ini?", "2. Kenapa Model Suara Ini?", "3. Kenapa Jadwal CAT Ini?", "4. Ringkasan 3 Keputusan"],
          techDrawer: "<strong>Ringkasan Keputusan Engineering:</strong> (1) Hanzi: FP16 MobileNetV2 96x96 dipilih karena 224x224 butuh 5,44x lipat FLOPs, ResNet/ViT melebihi budget 10 MB, dan ML Kit butuh unduhan eksternal. (2) Tone: Whisper/Google STT mengoreksi nada salah lewat model bahasa, sedangkan Pure CNN kehilangan konteks 200-450ms antar awal-ujung suku kata sehingga butuh BiGRU(unroll=True) dengan uses_select_tf_ops=false. (3) CAT: XGBoost butuh kompilasi NDK C++ ekstra di Android, sedangkan MLP 16 KB berjalan native di TFLite tanpa tambahan library.",
          notes: [
            "Teks Presentasi: Sebagai penutup, dosen mungkin bertanya kenapa tidak langsung memakai model terkenal seperti ResNet-50, Whisper, atau Anki SM-2? Silakan lihat perbandingan di tab Tulisan Hanzi ini.",
            "Teks Presentasi: Klik tab 'Suara & Nada'. Alasan terbesar menolak OpenAI Whisper dan Google STT adalah karena decoder bahasa mereka terlalu pintar: kalau siswa salah mengucap 'ma' nada 1 untuk kata kuda nada 3, AI besar sering mengoreksinya otomatis sehingga kesalahan siswa tidak pernah ketahuan!",
            "Teks Presentasi: Klik tab 'Penjadwal CAT'. Anki SM-2 bagus untuk kartu manual, tapi tidak bisa menebak peluang benar pada kata yang baru pertama kali muncul dan tidak menghitung beda kesulitan antar 5 tipe soal game. Sedangkan XGBoost tidak didukung langsung oleh TFLite standar Android.",
            "Teks Presentasi: Jadi kesimpulannya: MobileNetV2 (5,86 MB), Dual-Head ToneNet (6,88 MB), dan Half-Life CAT MLP (16 KB) bekerja sama secara offline di HP dengan total aset di bawah 13 MB dan akurasi teruji."
          ]
        }
      ],
      /* Localized canvas visual strings */
      canvas: {
        s1_inputTitle: "INPUT DARI SISWA",
        s1_in1: "Goresan Jari (min 2 garis)",
        s1_in2: "Suara Mikrofon (16 kHz, <= 2,4 dtk)",
        s1_in3: "Riwayat Benar, Salah & Waktu Jawab",
        s1_modelsTitle: "3 MODEL AI OFFLINE DI HP",
        s1_m1: "1. Mata: Hanzi CNN (5,86 MB · 1,98 ms)",
        s1_m1d: "896.020 gambar CASIA -> 3.087 huruf HSK",
        s1_m2: "2. Telinga: ToneNet (6,88 MB · 29,2 ms)",
        s1_m2d: "90.546 klip suara -> Kata + Nada 1-5",
        s1_m3: "3. Otak: Jadwal CAT (16,18 KB · 0,018 ms)",
        s1_m3d: "11.073 kata HSK -> Uji 1.000 murid sama",
        s1_outTitle: "HASIL KE GAME & SKRIPSI",
        s1_o1: "Nilai Battle: 120% Crit / 50% Hit / 0% Miss",
        s1_o2: "Tebak Kapan Siswa Hampir Lupa (72 jam)",
        s1_o3: "Jaga Soal di Zona Pas Belajar (70%-75%)",
        s2_st1: "1. Tangkap & Batas",
        s2_st2: "2. Besarkan Tengah 96x96",
        s2_st3: "3. Cari Garis & Sudut",
        s2_st4: "4. Top-3 dari 3.087 Huruf",
        s2_strokes: "Goresan",
        s2_margin: "Margin tepi putih 10%",
        s2_feats: ["Garis Datar", "Garis Tegak", "Sudut Siku", "Bentuk Radikal"],
        s2_win: "Masuk Top-3 (Top-5: 98,53%) -> BENAR",
        s2_multi: "Mode Kamus: Pisah huruf & Beam Search",
        s3_waveTitle: "1. Rekaman Mikrofon -> Potong Bagian Sunyi Awal & Akhir (Maks 2,4 dtk)",
        s3_trim: "Dipotong (Sunyi)",
        s3_melTitle: "2. Peta Panas Warna Bunyi Huruf + Penyama Volume Suara",
        s3_pitchTitle: "3. Kurva Naik-Turun Nada (Adil untuk Suara Pria & Wanita)",
        s3_compareTitle: "Bukti: Pria (~90 Hz) vs Wanita (~280 Hz)",
        s3_maleRaw: "Asli Pria ~90 Hz (Bas)",
        s3_femRaw: "Asli Wanita ~280 Hz (Tinggi)",
        s3_sameNorm: "Setelah Disamakan: 1 Bentuk Nada!",
        s3_tensorTitle: "4. Gabung Jadi Tabel Angka",
        s3_tensorSub: "80 Jalur Bunyi + 8 Jalur Nada -> Siap Cek AI",
        s4_inBox: "Tabel Ciri\n[240 x 88]",
        s4_trunk: "Pahami Konteks\nMaju & Mundur\n(120 langkah)",
        s4_head1: "Cabang A: Cek Kata & Potong Suku Kata",
        s4_gate: "Sekat Pemisah (Anti-Ganggu)",
        s4_highway: "Jalur Pintas Nada -> Cabang B",
        s4_head2: "Cabang B: Nilai Nada 1-5 (+ Aturan ni hao)",
        s4_mapTitle: "Peta Keputusan Skor (Klik / Seret Titik Putih)",
        s4_xAxis: "Kecocokan Bunyi Kata (Batas Minimum 65%)",
        s4_yAxis: "Skor Nada (Batas Crit 75%)",
        s4_miss: "MISS 0%\nSalah Kata",
        s4_hit: "HIT 50%\nNada Meleset",
        s4_crit: "CRIT 120%\nKata & Nada Pas",
        s4_probe: "Titik Uji",
        s5_easy: "Terlalu Gampang (>85%): Bosan",
        s5_flow: "ZONA PAS (70%-75%): Paling Cepat Menyerap",
        s5_hard: "Terlalu Susah (<50%): Bikin Frustrasi",
        s5_xAxis: "Kesulitan Kata HSK (Mudah -> Langka)",
        s5_yAxis: "Ingat %",
        s5_ruleLbl: "Engine A (Acak)",
        s5_mlLbl: "Engine B (CAT AI)",
        s5_retTitle: "Simulasi Ingatan 72 Jam",
        s5_retSub: "Pengulangan Terjadwal Menjaga Kata",
        s5_hrUnit: "j",
        s5_pairedTitle: "Engine A (Kocok) vs Engine B (AI CAT) · N = 1.000",
        s5_aucTitle: "ROC-AUC = 0,7418 (Brier 0,2036 · Half-Life MAE 0,1134)",
        s5_detTitle: "Deterministik (AUC ~ 0,99)",
        s5_detL1: "Kucing vs Anjing: jawaban pasti 100%.",
        s5_detL2: "Tidak ada unsur tebak atau terpeleset.",
        s5_memTitle: "Memori Siswa (Bayes Ceiling)",
        s5_memL1: "Di peluang benar 72%, 28% tetap salah acak.",
        s5_memL2: "Bahkan peramal sempurna terbentur batas acak!",
        s6_hTitle1: "1. Biaya Komputasi & Latensi CPU di HP",
        s6_hBar1Lbl: "224x224 atau ResNet-50",
        s6_hBar1Txt: "~5,44x FLOPs lebih berat (>10 MB)",
        s6_hBar2Lbl: "INT8 Dynamic MobileNetV2",
        s6_hBar2Txt: "3,19 MB · 3,54 ms (overhead dequant)",
        s6_hBar3Lbl: "FP16 MobileNetV2 (APK)",
        s6_hBar3Txt: "5,86 MB · 1,98 ms (Tercepat · 98,53% Top-5)",
        s6_hTitle2: "2. Mengapa Tidak Pakai ML Kit atau Grid 20x20?",
        s6_hBul1: "• ML Kit butuh unduhan eksternal & menutup probabilitas 3.087 huruf.",
        s6_hBul2: "• Grid 20x20 gagal saat user menulis miring atau menyambung.",
        s6_hBul3: "• MobileNetV2 FP16 memberi Top-5 (98,53%) dan +0,35 Beam Search Kamus.",
        s6_tTitle1: "1. Masalah Whisper / Google STT: Terlalu Pintar Mengoreksi!",
        s6_tBox1Title: "Whisper / OS STT",
        s6_tBox1L1: "Siswa bilang: 'ma1' (Nada 1) untuk 'ma3'",
        s6_tBox1L2: "AI bahasa koreksi otomatis -> '马 (ma3)'",
        s6_tBox2Title: "Dual-Head ToneNet (APK: 6,88 MB)",
        s6_tBox2L1: "Cabang Kata OK + Cabang Nada lapor: Nada 1!",
        s6_tBox2L2: "Menolak kata palsu 99,8% (tanpa cloud)",
        s6_tTitle2: "2. Pure CNN vs Unrolled BiGRU + stop_gradient",
        s6_tBul1: "• Pure CNN gagal menyambung lengkung Nada 2 vs Nada 3 sepanjang ~200-450ms.",
        s6_tBul2: "• Solusi kita: BiGRU(unroll=True) berjalan native tanpa SelectTF ops.",
        s6_cTitle1: "1. Kenapa Bukan Anki SM-2, XGBoost, atau Deep LSTM?",
        s6_cBul1: "• Anki SM-2: mengurus 1 kata terpisah, buta kata baru & waktu jawab.",
        s6_cBul2: "• XGBoost: tidak berjalan di interpreter TFLite bawaan tanpa C++ NDK.",
        s6_cBul3: "• MLP Kita: 16,18 KB · 0,018 ms untuk 64 kata sekaligus, 100% offline.",
        s6_cTitle2: "2. Total Paket 3 Model AI Terpasang di APK MaoCAT (< 13 MB)",
        s6_cBul4: "• Model 1 (Tulisan Hanzi FP16): 5,86 MB (1,98 ms)",
        s6_cBul5: "• Model 2 (Suara & Nada FP16): 6,88 MB (29,19 ms)",
        s6_cBul6: "• Model 3 (CAT Half-Life FP32): 0,016 MB (0,018 ms) -> Semua di bawah 50 ms!"
      }
    },

    en: {
      brandSub: "Three Offline Edge-AI Models for Mandarin Learning",
      notesLabel: "PRESENTATION SCRIPT",
      play: "Play",
      pause: "Pause",
      prevStep: "Back",
      nextStep: "Next",
      depthAwam: "Simple Mode",
      depthTech: "Tech Details",
      themeDark: "Ink Dark",
      themeLight: "Paper Light",
      notesBtn: "Script",
      keys: "Keys: Left/Right = Slide · 1-4 = Stage · N = Script · T = Theme · D = Tech Details",
      sourceFooter: "Verified Data: CASIA-HWDB (896,020), AISHELL-3 + BZNSYP (90,546), CAT Sim (11,073 vocab & 1,000 learners)",
      tabs: [
        "1. Big Picture",
        "2. Hanzi Writing",
        "3. Speech Features",
        "4. Dual-Head & Score",
        "5. CAT Scheduler",
        "6. Why These Models?"
      ],
      slides: [
        {
          title: "Three Offline AI Models Inside the Student's Phone",
          sub: "MaoCAT acts as Eyes (handwriting), Ears (speech & tones), and an Adaptive Brain (CAT-QUEST scheduler) running 100% offline inside the APK.",
          steps: ["Full System", "Eyes: Writing (896k)", "Ears: Speech (90.5k)", "Brain: CAT (1,000 Sim)"],
          techDrawer: "<strong>Deployed Parameter Summary:</strong> Model 1 MobileNetV2 (alpha=0.75, 3.06M params, FP16 5.86 MB, 1.98 ms) · Model 2 DualHead ToneNet (1.74M params, FP16 6.88 MB / INT8 5.38 MB) · Model 3 CAT Half-Life MLP (3,474 params, FP32 16.18 KB, 0.018 ms per 64-word batch).",
          notes: [
            "Script: Good morning/afternoon. My thesis builds MaoCAT, an offline-first Mandarin learning game powered by three small on-device models: Eyes for handwriting, Ears for speech tones, and an Adaptive Brain for spaced repetition.",
            "Script: Model 1 acts as Eyes. Trained on 896,020 CASIA-HWDB handwriting images, it classifies 3,087 HSK 1-9 characters in under 2 milliseconds.",
            "Script: Model 2 acts as Ears. Trained on 90,546 AISHELL-3 and BZNSYP clips across unseen speakers, it verifies both spoken words and Tones 1 through 5.",
            "Script: Model 3 drives the thesis experiment CAT-QUEST: a 16 KB Half-Life Memory scheduler benchmarked on 1,000 paired virtual learners targeting the 70%-75% learning Flow Zone."
          ]
        },
        {
          title: "Model 1: How AI Reads Handwritten Hanzi",
          sub: "No matter how small or off-center a student writes, pre-processing centers the ink into a clean 96x96 square before scanning 3,087 HSK classes.",
          steps: ["1. Capture Strokes", "2. Center to 96x96", "3. Scan Ink Patterns", "4. Top-3 & Twin Pairs"],
          stepCards: [
            { title: "1. Stroke Guard", badge: "Min 2 strokes", body: "Records touch points and blocks single-dot taps. Draw on the pad or pick a character preset." },
            { title: "2. Center Patch", badge: "96x96 square", body: "Crops the bounding box and scales it evenly to the center with a 10% white margin." },
            { title: "3. Extract Features", badge: "1.98 ms CPU", body: "Scans strokes, intersections, and radicals across 3,087 HSK character classes." },
            { title: "4. Top-3 & Twins", badge: "98.53% Top-5", body: "Battle accepts Top-3 matches. Real mistakes occur mostly on near-twin characters (晴 vs 睛)." }
          ],
          techDrawer: "<strong>Technical Specs [8.1]:</strong> CASIA-HWDB filtered from 7,330 raw folders to 3,087 HSK 1-9 classes (100% coverage): Train 416,745 + Val 46,305 (capped 150/class, no geometric flips) + writer-disjoint Test 432,970. Results: Top-1 92.67% (~2,861x random 0.0324%), Top-3 97.71%, Top-5 98.53%, Macro F1 92.68%. FP16 (5.86 MB, 1.98 ms) outperforms INT8 Dynamic (3.19 MB, 3.54 ms) by avoiding per-layer Depthwise Conv dequant overhead.",
          notes: [
            "Script: Draw directly on the left pad or click a preset. We enforce at least 2 strokes to prevent single-tap cheating.",
            "Script: Toggle 'Tiny / Corner Ink' to demonstrate centering: tiny corner writing is automatically cropped and centered cleanly inside a 96x96 white patch.",
            "Script: MobileNetV2 runs in 1.98 ms on CPU and reaches 92.67% Top-1 across 432,970 writer-disjoint test images (nearly 3,000x better than random chance across 3,087 characters).",
            "Script: Error analysis shows top confusions are visual near-twins like 晴 vs 睛 differing by one tiny bar. That is why Top-3 acceptance (Top-5 reaches 98.53%) and Dictionary multi-char Beam Search make UX smooth."
          ]
        },
        {
          title: "Model 2 (Part A): Turning Microphone Audio into Sound & Pitch Maps",
          sub: "Raw mic audio is trimmed of silence and split into a phonetic sound heatmap plus a speaker-normalized pitch curve fair to male and female voices.",
          steps: ["1. Trim Silence", "2. Sound Heatmap", "3. Fair Pitch Curve", "4. [240 x 88] Matrix"],
          stepCards: [
            { title: "1. Trim Silence", badge: "Max 2.4 sec", body: "Verifies real speech activity and clips dead air at the start and end cleanly." },
            { title: "2. Sound Map", badge: "80 Mel bands", body: "25ms slices form an acoustic color map of consonants and vowels while equalizing mic loudness." },
            { title: "3. Pitch Tracker", badge: "Male vs Female", body: "Tracks relative pitch changes around the speaker's own voice so deep and high voices align." },
            { title: "4. Feature Stack", badge: "240 x 88 grid", body: "Combines 80 sound channels and 8 pitch/energy cues; trained with speed and noise augmentation." }
          ],
          techDrawer: "<strong>Technical Specs [8.2]:</strong> 16 kHz mono PCM -> VAD (maxAbs >= 0.015, RMS >= 0.005) -> 80 HTK Log-Mel bins (20-7,600 Hz, 25ms/10ms, 512 FFT) with Global Active-Frame MVN preserving single-syllable vowel formants. 8 YIN-CMNDF channels (lags 35-213 = 75-457 Hz, dip < 0.22 + parabolic fit): norm_log_f0, global_log_f0 (170 Hz ref), delta_f0, delta2_f0, voicing_prob, norm_log_energy, delta_energy, low_mid_tilt.",
          notes: [
            "Script: Before grading speech, Step 1 checks audio activity and trims leading/trailing silence down to at most 2.4 seconds.",
            "Script: Step 2 converts sound into 80 Log-Mel bands so the model knows what phonemes were spoken while global normalization removes mic volume differences.",
            "Script: Step 3 solves voice height bias. Toggle 'Compare Male vs Female' above: a deep 90 Hz voice and a 280 Hz voice sit at different absolute frequencies, yet normalize into the exact same Mandarin tone contour!",
            "Script: Step 4 stacks everything into a [240 x 88] input matrix, augmented during training with speaking-rate shifts and microphone tilt."
          ]
        },
        {
          title: "Model 2 (Part B): Two-Branch Brain & 3-Zone Score Map",
          sub: "Splitting word verification from tone grading prevents conflicting learning goals and maps cleanly into Miss, Lenient Hit, and Crit combat tiers.",
          steps: ["1. Context Scan", "2. Word + Auto-Cut", "3. Tone + Sandhi", "4. 2D Score Map"],
          stepCards: [
            { title: "1. Two-Way Context", badge: "120 steps", body: "Compresses time to 20ms steps while reading acoustic flow forward and backward." },
            { title: "2. Word & Boundaries", badge: "89.17% phone", body: "Top branch verifies spoken phonemes and automatically locates syllable cuts without manual labels." },
            { title: "3. Tone 1-5 Grader", badge: "90.73% tone", body: "Bottom branch grades voiced vowel pitch contours and natively allows T3+T3 sandhi on 'ni hao'." },
            { title: "4. 3 Combat Zones", badge: "99.8% anti-foil", body: "Wrong words miss (0%); wrong tones still deal 50% hit; accurate tones land 120% Crit." }
          ],
          techDrawer: "<strong>Technical Specs [8.2]:</strong> Shared 2x subsampling (20 ms/step) + Multi-scale SepConv(3,5,9) + BiGRU(128). Head 1: Phoneme CTC (71 classes) + runtime Viterbi Forced Alignment (0.12% gap vs human TextGrids: 90.73% vs 90.85%). Head 2 uses tf.stop_gradient + Prosody Highway + Focal CE (gamma=1.5). Tested across 17 unseen speakers (8,992 clips; North 90.89% vs South 90.74%) and BZNSYP zero-shot (89.01%). APK uses FP16 (6.88 MB, 29.19 ms) for tight Viterbi logit parity (MaxDiff 0.00784 vs INT8 1.1686).",
          notes: [
            "Script: Why two branches? Consonant recognition needs pitch invariance, whereas tone grading depends strictly on pitch contours.",
            "Script: Branch A checks spoken phonemes and runs Viterbi forced alignment to slice multi-syllable words cleanly on-device.",
            "Script: A gradient stop separates them so tone losses do not distort consonant features, while a direct Prosody Highway feeds pitch into Branch B with T3+T3 sandhi rules. It achieves 90.73% unseen-speaker tone accuracy.",
            "Script: Drag the white dot on the 2D plot: Phone similarity under 65% rejects wrong words 99.8% of the time; tone errors fall fairly into 50% Lenient Hit; strong accuracy earns 120% Crit."
          ]
        },
        {
          title: "Model 3: Adaptive Brain (CAT-QUEST vs. Static Shuffle-Bag)",
          sub: "Comparing Android's current Shuffle-Bag (Engine A) against a tiny 16 KB Half-Life Regression model (Engine B) across 1,000 paired learners.",
          steps: ["1. Shuffle-Bag Limits", "2. Memory + Flow Target", "3. 1,000-Learner Results", "4. Why AUC 0.7418?"],
          stepCards: [
            { title: "1. Engine A Baseline", badge: "42.26% too hard", body: "Re-queues missed words 3 turns later, ignoring elapsed hours, word difficulty, and weak skills." },
            { title: "2. Engine B CAT AI", badge: "16.18 KB · 0.018ms", body: "Reads 12 live Room/session signals to predict forgetting half-life and target 72.5% recall." },
            { title: "3. Paired 1,000 Test", badge: "+15.09% Flow", body: "Raises Flow Zone adherence, cuts frustration by 17.06%, and lifts 72h solid retention from 0.00 to 1.29." },
            { title: "4. Coin-Flip Ceiling", badge: "ROC-AUC 0.7418", body: "At 72% true probability, learners still slip randomly ~28% of the time, capping theoretical AUC well below 1.0." }
          ],
          techDrawer: "<strong>Technical Specs [8.3]:</strong> 11,073 HSK 1-9 terms (difficulty 0.08-0.96). 12 observable Kotlin features -> Dense(64)->Dense(32)->Dense(16)->[p_recall, half_life_norm] (3,474 params), trained on 179,807 interactions (1,800 learners) + 40,213 val (400 learners). Exported via PureCatInferenceModule (MaxDiff 1e-7). Paired 1,000-learner benchmark (4x18 turns + 72h post-test): Flow 41.32%->56.41% (d=+1.04), Frustration 42.26%->25.20% (d=-1.16), 72h Retention 35.49%->40.28%, Weakest Modality +36.8%.",
          notes: [
            "Script: Model 3 powers our core thesis comparison. Currently Engine A shuffles flashcards like a deck, pushing 42.26% of turns into frustration (>50% difficulty).",
            "Script: Slide Student Ability and Elapsed Hours on the left! Engine B weighs only 16.18 KB, scores 64 candidates in 0.018 ms, and locks items inside the 70%-75% Flow Zone.",
            "Script: Across 1,000 cloned virtual learners tested over 4 sessions plus a 72-hour delayed exam, Engine B boosted Flow Zone time by +15.09% and lifted solidly retained words from 0.00 to 1.29.",
            "Script: Why is validation AUC 0.7418 rather than 0.95? Because real learner recall behaves like a biased coin flip: even an oracle knowing hidden ability cannot predict stochastic slips at 70% probability."
          ]
        },
        {
          title: "Why Choose These Three Models Over Popular Alternatives?",
          sub: "Architectural justification driven by offline mobile limits, response latency under 50 ms, and language-tutoring accuracy.",
          steps: ["1. Why This Writing AI?", "2. Why This Tone AI?", "3. Why This CAT AI?", "4. Full System Fit"],
          techDrawer: "<strong>Engineering Trade-Offs:</strong> Hanzi: 96x96 FP16 avoids 224x224's 5.44x FLOP cost and external ML Kit dependencies. Speech: LLM ASR (Whisper) masks wrong tones via language models, whereas pure CNN misses 200-450ms global tone arcs unless paired with unrolled BiGRU (uses_select_tf_ops=false). CAT: XGBoost requires extra C++ NDK binaries outside stock TFLite, whereas our 16 KB MLP runs natively.",
          notes: [
            "Script: Here is why we did not blindly drop heavy off-the-shelf models into MaoCAT. Let's start with Writing.",
            "Script: Switch to Speech & Tones: Whisper and OS STT auto-correct mispronounced tones using sentence context, hiding pronunciation mistakes instead of teaching learners!",
            "Script: Switch to CAT Scheduler: Anki SM-2 tracks one word at a time and cannot estimate unseen word probability or switch modalities smoothly, while XGBoost lacks native TFLite support.",
            "Script: Together, all three models sit under ~13 MB in the APK, run 100% offline, and answer our thesis trade-off question directly."
          ]
        }
      ],
      canvas: {
        s1_inputTitle: "STUDENT INPUTS",
        s1_in1: "Finger Ink (min 2 strokes)",
        s1_in2: "16 kHz Speech (<= 2.4 s)",
        s1_in3: "History: Errors, Streaks & Latency",
        s1_modelsTitle: "3 OFFLINE EDGE-AI MODELS",
        s1_m1: "1. Eyes: Hanzi CNN (5.86 MB · 1.98 ms)",
        s1_m1d: "896,020 CASIA images -> 3,087 HSK chars",
        s1_m2: "2. Ears: ToneNet (6.88 MB · 29.2 ms)",
        s1_m2d: "90,546 speech clips -> Word + Tones 1-5",
        s1_m3: "3. Brain: CAT MLP (16.18 KB · 0.018 ms)",
        s1_m3d: "11,073 vocab -> 1,000 paired test learners",
        s1_outTitle: "RPG GAME & THESIS OUTCOME",
        s1_o1: "Combat Tiers: 120% Crit / 50% Hit / 0% Miss",
        s1_o2: "Predict Forgetting Curves (+72h retention)",
        s1_o3: "Pinpoint Flow Zone Items (70%-75% Target)",
        s2_st1: "1. Capture Strokes",
        s2_st2: "2. Center 96x96",
        s2_st3: "3. Scan Ink Features",
        s2_st4: "4. Top-3 of 3,087",
        s2_strokes: "Strokes",
        s2_margin: "10% white padding",
        s2_feats: ["Flat Strokes", "Vertical Stems", "Corners", "Radicals"],
        s2_win: "In Top-3 (Top-5: 98.53%) -> HIT",
        s2_multi: "Dict Mode: Multi-char Beam Search",
        s3_waveTitle: "1. Mic Waveform -> Auto-Trim Leading/Trailing Silence (Max 2.4 s)",
        s3_trim: "Trimmed Silence",
        s3_melTitle: "2. Sound Heatmap (80 Mel) + Volume Equalization",
        s3_pitchTitle: "3. Normalized Tone Contour (Fair for Male & Female)",
        s3_compareTitle: "Proof: Deep Male (~90 Hz) vs High Female (~280 Hz)",
        s3_maleRaw: "Raw Male ~90 Hz",
        s3_femRaw: "Raw Female ~280 Hz",
        s3_sameNorm: "After Normalization: Identical Shape!",
        s3_tensorTitle: "4. Ready Matrix",
        s3_tensorSub: "80 Sound + 8 Pitch Channels Stacked",
        s4_inBox: "Input Grid\n[240 x 88]",
        s4_trunk: "Read Context\nForward & Back\n(120 steps)",
        s4_head1: "Branch A: Verify Word & Cut Syllables",
        s4_gate: "Gradient Gate (Task Shield)",
        s4_highway: "Pitch Highway -> Branch B",
        s4_head2: "Branch B: Score Tones 1-5 (+ ni hao Sandhi)",
        s4_mapTitle: "2D Score Decision Map (Click / Drag Probe Dot)",
        s4_xAxis: "Word Phoneme Match (Min 65%)",
        s4_yAxis: "Tone Accuracy (Crit 75%)",
        s4_miss: "MISS 0%\nWrong Word",
        s4_hit: "HIT 50%\nTone Off",
        s4_crit: "CRIT 120%\nExact Match",
        s4_probe: "Test Point",
        s5_easy: "Too Easy (>85%): Boredom",
        s5_flow: "FLOW ZONE (70%-75%): Optimal Challenge",
        s5_hard: "Too Hard (<50%): Frustration",
        s5_xAxis: "HSK Vocabulary Difficulty (Easy -> Rare)",
        s5_yAxis: "Recall %",
        s5_ruleLbl: "Engine A (Static)",
        s5_mlLbl: "Engine B (CAT AI)",
        s5_retTitle: "72-Hour Retention Curve",
        s5_retSub: "Timed Reviews Lock Words Above Recall Threshold",
        s5_hrUnit: "h",
        s5_pairedTitle: "Engine A (Shuffle) vs Engine B (CAT AI) · N = 1,000",
        s5_aucTitle: "ROC-AUC = 0.7418 (Brier 0.2036 · Half-Life MAE 0.1134)",
        s5_detTitle: "Deterministic Task (AUC ~ 0.99)",
        s5_detL1: "Cat vs Dog image: 100% deterministic truth.",
        s5_detL2: "Zero random human slip or lucky guess.",
        s5_memTitle: "Learner Memory (Bayes Ceiling)",
        s5_memL1: "At 72% true recall, learners slip ~28% of the time.",
        s5_memL2: "Even a crystal-ball oracle hits the random noise wall!",
        s6_hTitle1: "1. Compute FLOPs & On-Device CPU Latency",
        s6_hBar1Lbl: "224x224 or ResNet-50",
        s6_hBar1Txt: "~5.44x heavier FLOPs (>10 MB)",
        s6_hBar2Lbl: "INT8 Dynamic MobileNetV2",
        s6_hBar2Txt: "3.19 MB · 3.54 ms (dequant overhead)",
        s6_hBar3Lbl: "FP16 MobileNetV2 (APK)",
        s6_hBar3Txt: "5.86 MB · 1.98 ms (Fastest · 98.53% Top-5)",
        s6_hTitle2: "2. Why Not ML Kit Digital Ink or 20x20 Cosine?",
        s6_hBul1: "• ML Kit requires Play Services downloads and hides 3,087-class logits.",
        s6_hBul2: "• 20x20 cosine grids break when strokes shift or connect.",
        s6_hBul3: "• MobileNetV2 FP16 gives 98.53% Top-5 & +0.35 Dictionary Beam Search.",
        s6_tTitle1: "1. Why Whisper / Google STT Fail Tutor Grading: Auto-Correction!",
        s6_tBox1Title: "Whisper / OS STT",
        s6_tBox1L1: "Student says: 'ma1' (Tone 1) for 'ma3'",
        s6_tBox1L2: "LM silently fixes context -> '马 (ma3)'",
        s6_tBox2Title: "Dual-Head ToneNet (APK: 6.88 MB)",
        s6_tBox2L1: "Word Head OK + Tone Head flags: Tone 1!",
        s6_tBox2L2: "Blocks 99.8% foil words offline",
        s6_tTitle2: "2. Pure CNN vs Unrolled BiGRU + stop_gradient",
        s6_tBul1: "• Local CNNs lose full 200-450ms start-to-end arcs (Tone 2 vs Tone 3).",
        s6_tBul2: "• Our BiGRU(unroll=True) runs natively with uses_select_tf_ops = false.",
        s6_cTitle1: "1. Why Not Anki SM-2, XGBoost, or Deep LSTM?",
        s6_cBul1: "• Anki SM-2 tracks 1 word at a time; blind to new words & reaction ms.",
        s6_cBul2: "• XGBoost lacks native Android TFLite ops without custom C++ NDK libs.",
        s6_cBul3: "• Our MLP: 16.18 KB · 0.018 ms for 64 words, 100% offline.",
        s6_cTitle2: "2. Complete 3-Model APK Bundle (< 13 MB Total)",
        s6_cBul4: "• Model 1 (Hanzi Writing FP16): 5.86 MB (1.98 ms)",
        s6_cBul5: "• Model 2 (Speech & Tones FP16): 6.88 MB (29.19 ms)",
        s6_cBul6: "• Model 3 (CAT Half-Life FP32): 0.016 MB (0.018 ms) -> All under 50 ms!"
      }
    },

    zh: {
      brandSub: "面向汉语学习的手机端三离线 AI 模型",
      notesLabel: "演讲文稿",
      play: "播放",
      pause: "暂停",
      prevStep: "上一步",
      nextStep: "下一步",
      depthAwam: "通俗模式",
      depthTech: "技术细节",
      themeDark: "墨黑主题",
      themeLight: "宣纸亮色",
      notesBtn: "文稿",
      keys: "按键：左右方向键换页 · 1-4 选步骤 · N 开关文稿 · T 切换明暗 · D 切换技术细节",
      sourceFooter: "实测数据：CASIA-HWDB (896,020)、AISHELL-3 + BZNSYP (90,546)、CAT 模拟 (11,073 词与 1,000 名学生)",
      tabs: [
        "1. 架构总览",
        "2. 汉字手写识别",
        "3. 语音特征提取",
        "4. 双头评判与分区",
        "5. 自适应调度 CAT",
        "6. 方案选型对比"
      ],
      slides: [
        {
          title: "手机端完全离线的三大 AI 模型总览",
          sub: "MaoCAT 内置“眼睛（手写识别）”、“耳朵（发音声调）”与“自适应大脑（CAT-QUEST）”，全程无需联网即可完成评判与选题。",
          steps: ["全局架构", "眼睛：手写 (89.6万图)", "耳朵：声调 (9.05万条)", "大脑：调度 (1,000测试)"],
          techDrawer: "<strong>端侧参数摘要：</strong> 模型1 MobileNetV2 (alpha=0.75, FP16 5.86 MB, 1.98 ms) · 模型2 DualHead ToneNet (1.74M 参数, FP16 6.88 MB / INT8 5.38 MB) · 模型3 CAT Half-Life MLP (3,474 参数, FP32 16.18 KB, 0.018 ms/64词)。",
          notes: [
            "讲稿：各位老师好，本课题 MaoCAT 在手机端集成了三个完全离线的轻量模型：识别手写汉字的视觉模型、评判普通话声调的语音模型，以及控制题目难度的 CAT-QUEST 调度模型。",
            "讲稿：第一路相当于眼睛，基于 896,020 张 CASIA-HWDB 手写样本训练，可在 2 毫秒内区分 3,087 个 HSK 1-9 级汉字。",
            "讲稿：第二路相当于耳朵，基于 90,546 条 AISHELL-3 与 BZNSYP 跨库语音验证，同步判断词音与一至五声调。",
            "讲稿：第三路是论文核心对比实验 CAT-QUEST：在 1,000 名成对模拟学生对比中，动态挑选 70%-75% 心流区的题目。"
          ]
        },
        {
          title: "模型 1：AI 如何看懂手写汉字 (MobileNetV2)",
          sub: "无论字写得多偏或多小，系统先自动居中缩放为 96x96 标准方块，再比对 3,087 个 HSK 汉字。",
          steps: ["1. 采集笔迹", "2. 居中缩放 96x96", "3. 提取笔画特征", "4. Top-3 与相似字"],
          stepCards: [
            { title: "1. 笔迹防作弊", badge: "至少 2 笔", body: "记录坐标轨迹并拦截单点误触。可在左侧画板手写测试。" },
            { title: "2. 居中归一化", badge: "96x96 方格", body: "裁剪紧凑包围盒并留白 10% 等比放大居中，保证字形不变形。" },
            { title: "3. 扫描特征", badge: "1.98 毫秒", body: "逐层提取横竖折角与部首特征，输出 3,087 类概率。" },
            { title: "4. Top-3 与孪生错例", badge: "98.53% Top-5", body: "战斗中前三名即判对；实际错例集中在 晴/睛、洒/酒 等极似汉字。" }
          ],
          techDrawer: "<strong>技术细节 [8.1]：</strong> CASIA-HWDB 从 7,330 原始目录筛选至 3,087 HSK 1-9 类（100% 覆盖）：Train 416,745 + Val 46,305（每类上限 150，严禁翻转破坏字义）+ 独立书写人 Test 432,970。Top-1 92.67%（为随机猜测 0.0324% 的 2,861 倍）、Top-5 98.53%。选用 FP16 (5.86 MB, 1.98 ms) 而非 INT8 (3.54 ms)，避免深度卷积动态反量化额外耗时。",
          notes: [
            "讲稿：可在左侧手写板书写或选择示例汉字，系统要求至少两笔，防止单点作弊。",
            "讲稿：勾选“角落小字测试”可见核心预处理：角落小字会自动裁剪并放大居中到 96x96 白底画布，避免窄字被压扁。",
            "讲稿：网络在 432,970 张未见书写者测试图上达到 92.67% Top-1 与 98.53% Top-5，CPU 推理仅 1.98 毫秒。",
            "讲稿：错误几乎全部来自“晴与睛”“洒与酒”等差一横的相似字，因此 Top-3 机制结合词典多字束搜索使书写体验顺畅可靠。"
          ]
        },
        {
          title: "模型 2（上）：将麦克风语音转为频谱与归一化音高曲线",
          sub: "先切除静音，再提取音素热力图与说话人归一化声调曲线，让低沉男声与清亮女声处于同一标尺。",
          steps: ["1. 切除静音", "2. 声音热力图", "3. 男女同尺音高", "4. 输入矩阵"],
          stepCards: [
            { title: "1. 静音裁剪", badge: "最长 2.4 秒", body: "检测真实人声后自动剪掉首尾空白，保留核心发音段。" },
            { title: "2. 声音色块图", badge: "80 维梅尔谱", body: "按 25ms 切分声波识别声母韵母，并自动消除麦克风音量差异。" },
            { title: "3. 声调音高轨迹", badge: "男声 vs 女声", body: "按说话人自身平均音高归一化，使男声女声呈现完全一致的调型曲线。" },
            { title: "4. 特征拼接", badge: "240 x 88 矩阵", body: "拼接 80 维频谱与 8 维韵律通道，并加入语速与噪声增强训练。" }
          ],
          techDrawer: "<strong>技术细节 [8.2]：</strong> 16 kHz 单声道 -> VAD 校验 -> 80 维 HTK Log-Mel（20-7,600 Hz，全局有效帧 MVN 保留短元音共振峰）+ 8 维 YIN-CMNDF 基频韵律特征（lag 35-213，阈值 <0.22，含一二阶差分、浊音概率与频谱倾斜），形成 [1, 240, 88] 标准张量。",
          notes: [
            "讲稿：语音首先经过静音裁剪，确保最多保留 2.4 秒有效发音。",
            "讲稿：第二步生成 80 维声学热力图判断说了什么字，同时消除不同手机麦克风的音量差别。",
            "讲稿：点击上方“对比男声与女声”：原始基频分别约 90 Hz 与 280 Hz，但经过说话人内归一化后，二者的三声折线完全重合！",
            "讲稿：最后合并为 240x88 矩阵，并在训练时注入快慢语速和频响倾斜以增强实地鲁棒性。"
          ]
        },
        {
          title: "模型 2（下）：双分支大脑与三维战斗判定区",
          sub: "将“认字纠错”与“声调打分”拆成两条独立通路，借助二维评分边界清晰反馈三档教学结果。",
          steps: ["1. 上下文压缩", "2. 分支A 认词切分", "3. 分支B 声调与变调", "4. 二维分数边界"],
          stepCards: [
            { title: "1. 双向时序", badge: "120 时间步", body: "压缩至每步 20ms，同时向前向后读取完整发音连贯脉络。" },
            { title: "2. 认词与切分", badge: "89.17% 音素", body: "分支 A 核对读音是否正确，并自动切分音节边界，无需人工标注。" },
            { title: "3. 声调评判", badge: "90.73% 声调", body: "分支 B 仅在浊音元音帧统计 1-5 声调，并原生兼容“你好”三声连读变调。" },
            { title: "4. 三档战斗区", badge: "99.8% 拒错词", body: "错词 0% Miss，词对调错 50% 宽容命中，词调全对触发 120% 暴击。" }
          ],
          techDrawer: "<strong>技术细节 [8.2]：</strong> 2x 下采样 + 多尺度 SepConv(3,5,9) + BiGRU(128)。分支 A 输出 71 类音素 CTC 并做端侧 Viterbi 强制对齐（与人工 TextGrid 仅差 0.12%：90.73% vs 90.85%）。分支 B 引入 tf.stop_gradient 与韵律直连高速路 + Focal CE。17 位独立新说话人测试（8,992 条）南北方差仅 0.15%，BZNSYP 跨库零样本达 89.01%。APK 选用 FP16 (6.88 MB) 保障 Viterbi 数值一致。",
          notes: [
            "讲稿：之所以设计双分支，是因为认辅音需要忽略音高，而判声调则高度依赖音高。",
            "讲稿：分支 A 核验读对词与否，同时运行 Viterbi 算法在手机端自动切出每个音节的起止时刻。",
            "讲稿：中间用梯度隔离防止任务干扰，并设韵律捷径辅助分支 B 在浊音段评估五种声调及变调，新说话人测试达 90.73%。",
            "讲稿：右侧坐标图可任意拖动测试点：音素匹配低于 65% 直接拒识（防作弊率 99.8%），只错声调给予 50% 鼓励命中，完美发音触发 120% 暴击。"
          ]
        },
        {
          title: "模型 3：自适应选题大脑 (CAT-QUEST vs. 传统洗牌)",
          sub: "论文核心对照实验：用仅 16 KB 的遗忘半衰期神经网络替代随机洗牌，在 1,000 名成对模拟学生中验证学习效率。",
          steps: ["1. 洗牌痛点", "2. 记忆曲线与心流区", "3. 1,000 人对比结果", "4. 为何 AUC 0.7418 已强"],
          stepCards: [
            { title: "1. 传统洗牌 (Engine A)", badge: "42.26% 过难", body: "仅简单延后错词 3 回合，完全无视时间流逝与词难度差异。" },
            { title: "2. 智能调度 (Engine B)", badge: "16.18 KB · 0.018ms", body: "读取手机端 12 项表现特征，估算回忆率与半衰期，精准锁定约 72.5% 心流区。" },
            { title: "3. 成对千人实测", badge: "+15.09% 心流区", body: "过难比例锐减 17.06%，72 小时牢固记忆词数从 0.00 升至 1.29。" },
            { title: "4. 抛硬币天花板", badge: "AUC 0.7418", body: "人在 72% 成功率下仍有随机失误，因此随机答题 AUC 理论上限远低于 1.0。" }
          ],
          techDrawer: "<strong>技术细节 [8.3]：</strong> 11,073 词 HSK 静态难度 (0.08-0.96)。12 维 Room/会话特征输入 3 层轻量 MLP（3,474 参数），经 179,807 训练交互 + 40,213 验证交互拟合，采用 PureCatInferenceModule 规避 Keras 3 导出丢失权重问题。1,000 名克隆学生 72 回合+72 小时后测对比：心流区 41.32%->56.41% (d=+1.04)，受挫率 42.26%->25.20% (d=-1.16)，72 小时保留率 35.49%->40.28%，最弱题型提升 +36.8%。",
          notes: [
            "讲稿：模型 3 是论文核心对照实验。传统洗牌 Engine A 会把 42.26% 的题目派到过难受挫区，也不懂间隔复习。",
            "讲稿：拖动左侧学生能力与经过时间滑块，16.18 KB 的 Engine B 可在 0.018 毫秒内评估 64 个候选词，瞄准 70%-75% 心流区。",
            "讲稿：在 1,000 名能力完全一致的成对学生实验中，Engine B 让心流区提升 +15.09%，72 小时后测牢固记住的词从 0.00 提高到 1.29。",
            "讲稿：最后解释 AUC 0.7418：真实做题带有随机性，就像抛概率 72% 的硬币，理论上都不存在 1.00 的完美预测。"
          ]
        },
        {
          title: "选型论证：为何不直接使用更热门的现成大模型？",
          sub: "结合移动端离线包体积限制、<50ms 实时交互门槛以及外语发音纠错的本质需求做出工程取舍。",
          steps: ["1. 手写方案对比", "2. 语音方案对比", "3. 调度方案对比", "4. 总结三合一"],
          techDrawer: "<strong>选型要点：</strong> 手写放弃 224x224（计算量 5.44 倍）与外部 ML Kit 黑盒；语音放弃会自动“脑补改对错误声调”的 Whisper 与缺乏全局脉络的纯 CNN；调度放弃需额外编译 C++ NDK 的 XGBoost 与只管单字复习的 SM-2。",
          notes: [
            "讲稿：这里回答答辩常见问题：为什么不选用更出名的大模型？以手写为例，重型网络和 224x224 输入不仅占体积且会造成多字查询卡顿。",
            "讲稿：切换到语音标签：Whisper 和系统语音识别内置语言模型，会自动把学生读错的声调纠正成正确汉字，反而掩盖发音错误！",
            "讲稿：切换到调度标签：Anki SM-2 无法对首次见到的生词估分，XGBoost 则需在安卓额外打包 C++ 库。",
            "讲稿：综上，三个定制轻量模型总资产不足 13 MB，全部毫秒级离线跑在本地。"
          ]
        }
      ],
      canvas: {
        s1_inputTitle: "学生多模态输入",
        s1_in1: "手指手写轨迹（至少 2 笔）",
        s1_in2: "16 kHz 麦克风语音（<= 2.4 秒）",
        s1_in3: "错题、连对次数与反应耗时",
        s1_modelsTitle: "手机端 3 个离线 AI 模型",
        s1_m1: "1. 眼睛：手写 CNN (5.86 MB · 1.98 ms)",
        s1_m1d: "896,020 张图片 -> 3,087 汉字",
        s1_m2: "2. 耳朵：双头声调 (6.88 MB · 29.2 ms)",
        s1_m2d: "90,546 条语音 -> 认词 + 1-5 声调",
        s1_m3: "3. 大脑：CAT 调度 (16.18 KB · 0.018 ms)",
        s1_m3d: "11,073 词表 -> 1,000 成对模拟验证",
        s1_outTitle: "战斗判定与论文闭环",
        s1_o1: "战斗伤害：120% 暴击 / 50% 命中 / 0% 错",
        s1_o2: "预测遗忘曲线并强化 72 小时留存",
        s1_o3: "持续锁定 70%-75% 最佳学习心流区",
        s2_st1: "1. 采集笔迹",
        s2_st2: "2. 居中 96x96",
        s2_st3: "3. 扫描笔画特征",
        s2_st4: "4. 3,087 字取前 3",
        s2_strokes: "笔画数",
        s2_margin: "四周 10% 白边",
        s2_feats: ["横画特征", "竖画特征", "折角拐点", "偏旁部首"],
        s2_win: "进入前三 (Top-5: 98.53%) -> 判对",
        s2_multi: "词典模式：多字切分 + 束搜索",
        s3_waveTitle: "1. 录音波形 -> 自动剪掉首尾空白静音（保留 <= 2.4 秒）",
        s3_trim: "静音切除",
        s3_melTitle: "2. 声音热力图（辨认字音）+ 音量平衡",
        s3_pitchTitle: "3. 归一化声调曲线（男女同尺对比）",
        s3_compareTitle: "同尺验证：低沉男声 (~90 Hz) vs 女声 (~280 Hz)",
        s3_maleRaw: "原始男声 ~90 Hz",
        s3_femRaw: "原始女声 ~280 Hz",
        s3_sameNorm: "归一化后：完全重合的调型！",
        s3_tensorTitle: "4. 特征输入矩阵",
        s3_tensorSub: "80 维频谱 + 8 维音高韵律拼接完成",
        s4_inBox: "特征输入\n[240 x 88]",
        s4_trunk: "双向阅读\n发音上下文\n(120 步)",
        s4_head1: "分支 A：认词对错与自动切音节",
        s4_gate: "梯度隔离闸 (防相互干扰)",
        s4_highway: "音高直连高速路 -> 分支 B",
        s4_head2: "分支 B：评判 1-5 声调（含三声变调）",
        s4_mapTitle: "二维决策边界图（拖动白点测试判定）",
        s4_xAxis: "音素词音相似度（门槛 65%）",
        s4_yAxis: "声调得分（门槛 75%）",
        s4_miss: "MISS 0%\n读错词",
        s4_hit: "HIT 50%\n声调偏差",
        s4_crit: "CRIT 120%\n词调皆准",
        s4_probe: "当前测点",
        s5_easy: "太简单 (>85%)：容易枯燥",
        s5_flow: "心流区 (70%-75%)：吸收最快",
        s5_hard: "太难 (<50%)：容易放弃",
        s5_xAxis: "HSK 词汇难度（由易到难）",
        s5_yAxis: "记住概率",
        s5_ruleLbl: "Engine A (洗牌)",
        s5_mlLbl: "Engine B (AI 调度)",
        s5_retTitle: "72 小时后记忆保留对比",
        s5_retSub: "按半衰期及时复习有效防止彻底遗忘",
        s5_hrUnit: "h",
        s5_pairedTitle: "Engine A (洗牌) vs Engine B (AI 调度) · N = 1,000",
        s5_aucTitle: "ROC-AUC = 0.7418 (Brier 0.2036 · 半衰期 MAE 0.1134)",
        s5_detTitle: "确定性图像任务 (AUC ~ 0.99)",
        s5_detL1: "例如猫狗分类：标准答案 100% 固定。",
        s5_detL2: "几乎不存在临场随机手滑失误。",
        s5_memTitle: "人类记忆预测 (Bayes 理论上限)",
        s5_memL1: "即便真实掌握度 72%，仍有约 28% 随机失误。",
        s5_memL2: "神谕级完美模型也无法突破噪声天花板！",
        s6_hTitle1: "1. 手机端计算量与 CPU 推理耗时对比",
        s6_hBar1Lbl: "224x224 或 ResNet-50",
        s6_hBar1Txt: "计算量约 5.44 倍 (>10 MB)",
        s6_hBar2Lbl: "INT8 Dynamic MobileNetV2",
        s6_hBar2Txt: "3.19 MB · 3.54 ms (反量化额外耗时)",
        s6_hBar3Lbl: "FP16 MobileNetV2 (APK)",
        s6_hBar3Txt: "5.86 MB · 1.98 ms (最快 · 98.53% Top-5)",
        s6_hTitle2: "2. 为何不用 ML Kit 或 20x20 网格余弦匹配？",
        s6_hBul1: "• ML Kit 需外部下载服务，且封闭 3,087 类底层概率。",
        s6_hBul2: "• 20x20 网格匹配一旦写歪或连笔即急剧掉分。",
        s6_hBul3: "• MobileNetV2 FP16 兼具 98.53% Top-5 与 +0.35 词典束搜索。",
        s6_tTitle1: "1. Whisper / 系统 STT 的缺陷：过度自动纠错！",
        s6_tBox1Title: "Whisper / 系统语音识别",
        s6_tBox1L1: "学生错误把马读作一声：'ma1'",
        s6_tBox1L2: "语言模型自动脑补纠正 -> '马 (ma3)'",
        s6_tBox2Title: "双头 ToneNet (APK: 6.88 MB)",
        s6_tBox2L1: "认词头通过，但声调头如实告警：第一声！",
        s6_tBox2L2: "99.8% 离线拦截错词作弊",
        s6_tTitle2: "2. 纯 CNN 对比 展开式 BiGRU + 梯度隔离",
        s6_tBul1: "• 纯局部 CNN 难以跨越 200-450ms 完整音节区分二声与三声。",
        s6_tBul2: "• 本方案 BiGRU(unroll=True) 无需 SelectTF 算子即可原生跑在端侧。",
        s6_cTitle1: "1. 为何放弃 Anki SM-2、XGBoost 或深度 LSTM？",
        s6_cBul1: "• Anki SM-2 孤立追踪单字，无法预测未见新词或作答耗时。",
        s6_cBul2: "• XGBoost 无法原生跑在标准安卓 TFLite 中，需额外打包 C++ NDK。",
        s6_cBul3: "• 轻量 MLP 仅 16.18 KB · 0.018 ms 批量评价 64 词，全离线运行。",
        s6_cTitle2: "2. 实装进 MaoCAT APK 的三大模型总账 (< 13 MB)",
        s6_cBul4: "• 模型 1（汉字手写 FP16）：5.86 MB (1.98 ms)",
        s6_cBul5: "• 模型 2（语音声调 FP16）：6.88 MB (29.19 ms)",
        s6_cBul6: "• 模型 3（CAT 半衰期 FP32）：0.016 MB (0.018 ms) -> 全部低于 50 ms！"
      }
    }
  },

  hanziPresets: {
    "好": [
      [{ x: 0.25, y: 0.20 }, { x: 0.22, y: 0.46 }, { x: 0.41, y: 0.68 }],
      [{ x: 0.40, y: 0.35 }, { x: 0.34, y: 0.62 }, { x: 0.18, y: 0.82 }],
      [{ x: 0.12, y: 0.44 }, { x: 0.46, y: 0.41 }],
      [{ x: 0.54, y: 0.23 }, { x: 0.79, y: 0.23 }, { x: 0.67, y: 0.39 }],
      [{ x: 0.67, y: 0.39 }, { x: 0.69, y: 0.83 }, { x: 0.58, y: 0.75 }],
      [{ x: 0.49, y: 0.53 }, { x: 0.88, y: 0.53 }]
    ],
    "晴": [
      [{ x: 0.16, y: 0.26 }, { x: 0.16, y: 0.74 }],
      [{ x: 0.16, y: 0.26 }, { x: 0.34, y: 0.26 }, { x: 0.34, y: 0.74 }, { x: 0.16, y: 0.74 }],
      [{ x: 0.16, y: 0.50 }, { x: 0.34, y: 0.50 }],
      [{ x: 0.46, y: 0.24 }, { x: 0.84, y: 0.24 }],
      [{ x: 0.65, y: 0.14 }, { x: 0.65, y: 0.46 }],
      [{ x: 0.44, y: 0.46 }, { x: 0.86, y: 0.46 }],
      [{ x: 0.51, y: 0.56 }, { x: 0.79, y: 0.56 }, { x: 0.79, y: 0.86 }],
      [{ x: 0.51, y: 0.56 }, { x: 0.51, y: 0.86 }]
    ],
    "水": [
      [{ x: 0.50, y: 0.14 }, { x: 0.50, y: 0.86 }, { x: 0.40, y: 0.77 }],
      [{ x: 0.18, y: 0.42 }, { x: 0.39, y: 0.42 }, { x: 0.19, y: 0.74 }],
      [{ x: 0.78, y: 0.28 }, { x: 0.55, y: 0.48 }],
      [{ x: 0.54, y: 0.47 }, { x: 0.84, y: 0.78 }]
    ],
    "龙": [
      [{ x: 0.20, y: 0.34 }, { x: 0.80, y: 0.30 }],
      [{ x: 0.47, y: 0.14 }, { x: 0.42, y: 0.52 }, { x: 0.20, y: 0.82 }],
      [{ x: 0.48, y: 0.36 }, { x: 0.53, y: 0.78 }, { x: 0.82, y: 0.80 }, { x: 0.83, y: 0.67 }],
      [{ x: 0.74, y: 0.48 }, { x: 0.56, y: 0.69 }],
      [{ x: 0.65, y: 0.17 }, { x: 0.73, y: 0.25 }]
    ]
  },

  hanziRankPresets: {
    "好": [{ ch: "好", score: 0.954 }, { ch: "如", score: 0.028 }, { ch: "妈", score: 0.009 }],
    "晴": [{ ch: "晴", score: 0.882 }, { ch: "睛", score: 0.091 }, { ch: "暗", score: 0.011 }],
    "水": [{ ch: "水", score: 0.968 }, { ch: "永", score: 0.019 }, { ch: "冰", score: 0.006 }],
    "龙": [{ ch: "龙", score: 0.941 }, { ch: "尤", score: 0.032 }, { ch: "犬", score: 0.011 }]
  },

  tonePresets: {
    t1: { labelId: "Nada 1 · ma1 (妈)", labelEn: "Tone 1 · ma1 (妈)", labelZh: "第一声 · ma1 (妈)", syllables: ["ma (T1)"], curve: t => 0.78 + 0.02 * Math.sin(t * 9), toneProbs: [0.04, 0.89, 0.03, 0.02, 0.04, 0.02], sim: 92, score: 89 },
    t2: { labelId: "Nada 2 · ma2 (麻)", labelEn: "Tone 2 · ma2 (麻)", labelZh: "第二声 · ma2 (麻)", syllables: ["ma (T2)"], curve: t => 0.34 + 0.48 * Math.pow(t, 1.15), toneProbs: [0.04, 0.05, 0.86, 0.06, 0.01, 0.02], sim: 90, score: 86 },
    t3: { labelId: "Nada 3 · ma3 (马)", labelEn: "Tone 3 · ma3 (马)", labelZh: "第三声 · ma3 (马)", syllables: ["ma (T3)"], curve: t => 0.56 - 0.36 * Math.sin(Math.min(1, t * 1.15) * Math.PI * 0.85) + (t > 0.65 ? (t - 0.65) * 0.62 : 0), toneProbs: [0.04, 0.01, 0.06, 0.88, 0.03, 0.02], sim: 91, score: 88 },
    t4: { labelId: "Nada 4 · ma4 (骂)", labelEn: "Tone 4 · ma4 (骂)", labelZh: "第四声 · ma4 (骂)", syllables: ["ma (T4)"], curve: t => 0.86 - 0.68 * Math.pow(t, 0.9), toneProbs: [0.04, 0.04, 0.01, 0.02, 0.91, 0.02], sim: 94, score: 91 },
    sandhi: { labelId: "ni hao (Sandhi 3+3)", labelEn: "ni hao (Sandhi 3+3)", labelZh: "你好 (三声变调 3+3)", syllables: ["ni (T3->T2)", "hao (T3)"], curve: t => t < 0.48 ? 0.30 + 0.46 * (t / 0.48) : 0.54 - 0.34 * Math.sin(((t - 0.48) / 0.52) * Math.PI * 0.88) + (t > 0.8 ? (t - 0.8) * 0.5 : 0), toneProbs: [0.04, 0.03, 0.78, 0.14, 0.02, 0.03], sim: 93, score: 84 }
  },

  comparisons: {
    hanzi: {
      id: [
        { id: "ours_mnet", name: "MobileNetV2 (alpha=0.75, FP16, 96x96)", tag: "DIPILIH", type: "ours", reason: "Ukuran cuma 5,86 MB dan latensi 1,98 ms (lebih cepat dari INT8 3,54 ms), akurasi Top-5 98,53%, serta membuka daftar probabilitas 3.087 huruf untuk mode Kamus multi-huruf." },
        { id: "heavy_cnn", name: "CNN Berat (ResNet-50 / ViT) atau 224x224", tag: "TERLALU BERAT", type: "reject", reason: "Input 224x224 memakan komputasi ~5,44 kali lipat lebih mahal dibanding 96x96; CNN berat melampaui batas ukuran < 10 MB dan bikin lag saat scan 2-5 slot huruf sekaligus." },
        { id: "mlkit_grid", name: "ML Kit Digital Ink / Grid Cosine 20x20", tag: "TERBATAS", type: "warn", reason: "ML Kit perlu unduhan model eksternal Google Play Services dan tertutup metriknya; metode Grid 20x20 rapuh saat coretan bergeser atau tulisannya agak miring." }
      ],
      en: [
        { id: "ours_mnet", name: "MobileNetV2 (alpha=0.75, FP16, 96x96)", tag: "CHOSEN", type: "ours", reason: "5.86 MB and 1.98 ms mean latency (faster than INT8 Dynamic at 3.54 ms), 98.53% Top-5 accuracy, and full 3,087-class Softmax probabilities for multi-char Beam Search." },
        { id: "heavy_cnn", name: "Heavy CNNs (ResNet-50 / ViT) or 224x224", tag: "TOO HEAVY", type: "reject", reason: "224x224 requires ~5.44x more FLOPs for simple black-on-white strokes; heavy backbones blow past the 10 MB budget and stall multi-slot Kamus clustering." },
        { id: "mlkit_grid", name: "ML Kit Digital Ink / 20x20 Grid Cosine", tag: "LIMITED", type: "warn", reason: "ML Kit requires external Play Services downloads and hides per-class metrics; 20x20 Grid Cosine fails easily when strokes shift or slant." }
      ],
      zh: [
        { id: "ours_mnet", name: "MobileNetV2 (alpha=0.75, FP16, 96x96)", tag: "本方案", type: "ours", reason: "仅 5.86 MB 与 1.98 ms（比 INT8 的 3.54 ms 更快），Top-5 达 98.53%，同时支持多字词典束搜索。" },
        { id: "heavy_cnn", name: "重型网络 (ResNet-50 / ViT) 或 224x224", tag: "算力过重", type: "reject", reason: "224x224 计算量为 96x96 的 5.44 倍，体积超 10 MB 预算，且多字连续推理易卡顿。" },
        { id: "mlkit_grid", name: "ML Kit 或 20x20 网格余弦匹配", tag: "受限", type: "warn", reason: "ML Kit 依赖谷歌组件下载且封闭底层概率；20x20 网格匹配在写歪或连笔时迅速失效。" }
      ]
    },
    tone: {
      id: [
        { id: "ours_tone", name: "Dual-Head ToneNet (Unrolled BiGRU, FP16)", tag: "DIPILIH", type: "ours", reason: "Ukuran 6,88 MB (atau INT8 5,38 MB / 13,43 ms) tanpa SelectTF ops. Memisahkan cabang Kata vs Nada sehingga nilai nada tetap jujur (90,73% unseen speaker) dan tolak kata palsu 99,8%." },
        { id: "whisper_stt", name: "Whisper / Wav2Vec 2.0 / Google STT", tag: "AUTO-KOREKSI", type: "reject", reason: "Model bahasa Whisper sering diam-diam membetulkan nada yang salah menjadi huruf sesuai konteks kalimat, sehingga kesalahan nada murid tidak terdeteksi. STT juga butuh internet." },
        { id: "pure_cnn", name: "Pure CNN Tanpa BiGRU / Conformer Dikte", tag: "KURANG KONTEKS", type: "warn", reason: "Konvolusi murni kesulitan melihat lengkungan utuh Nada 2 vs Nada 3 dari awal ke ujung suku kata (~200-450 ms); Conformer dikte kalimat tidak cocok untuk penilaian flashcard per suku kata." }
      ],
      en: [
        { id: "ours_tone", name: "Dual-Head ToneNet (Unrolled BiGRU, FP16)", tag: "CHOSEN", type: "ours", reason: "6.88 MB (or INT8 5.38 MB / 13.43 ms) with zero SelectTF ops. Decouples Word CTC from acoustic Tone grading (90.73% unseen speaker acc, 99.8% foil rejection)." },
        { id: "whisper_stt", name: "Whisper / Wav2Vec 2.0 / Google STT", tag: "AUTO-CORRECTS", type: "reject", reason: "Whisper's language decoder silently corrects mispronounced tones into plausible context words, hiding errors. Standard STT is tone-blind and network-dependent." },
        { id: "pure_cnn", name: "Pure CNN Only / Dictation Conformer", tag: "LIMITED SPAN", type: "warn", reason: "Local CNNs struggle to connect start-to-end syllable inflections across 200-450 ms (Tone 2 vs Tone 3); dictation Conformers lack syllable-level prosodic grading." }
      ],
      zh: [
        { id: "ours_tone", name: "双头 ToneNet (展开 BiGRU, FP16)", tag: "本方案", type: "ours", reason: "体积 6.88 MB（INT8 仅 5.38 MB / 13.43 ms），无 SelectTF 算子，独立评判词音与声调（90.73% 准确率，99.8% 拒错词）。" },
        { id: "whisper_stt", name: "Whisper / Wav2Vec 2.0 / 系统 STT", tag: "会掩盖错调", type: "reject", reason: "大型识别模型内置语言模型会自动纠错，掩盖学习者真实的声调发音问题，且体积极重或依赖联网。" },
        { id: "pure_cnn", name: "纯卷积 CNN / 长句听写 Conformer", tag: "跨度不足", type: "warn", reason: "纯局部卷积难以追踪完整音节内（200-450ms）的二三声升降走势；听写模型则不适于单字词卡声调打分。" }
      ]
    },
    cat: {
      id: [
        { id: "ours_cat", name: "Lightweight MLP + Policy Wrapper (16,18 KB)", tag: "DIPILIH", type: "ours", reason: "Cuma 3.474 parameter, memproses 64 kata dalam 0,018 ms langsung di TFLite bawaan Android. Menaikkan Zona Pas +15,09% dan retensi 72 jam dari 0,00 ke 1,29 kata kokoh." },
        { id: "sm2_shuffle", name: "Rule Shuffle-Bag (Engine A) / Anki SM-2", tag: "BUTA KONTEKS", type: "warn", reason: "Shuffle-Bag membuat 42,26% giliran terlalu susah; SM-2 menilai kata per kata tanpa bisa memperkirakan probabilitas kata baru yang belum pernah dilihat serta mengabaikan waktu jawab (ms)." },
        { id: "xgb_lstm", name: "XGBoost Tabular / Deep LSTM / Server ML", tag: "HAMBATAN DEPLOY", type: "reject", reason: "XGBoost tidak didukung native TFLite sehingga perlu kompilasi C++ ekstra di APK; Deep LSTM lambat saat sesi singkat; ML server gagal total saat offline." }
      ],
      en: [
        { id: "ours_cat", name: "Lightweight MLP + Policy Wrapper (16.18 KB)", tag: "CHOSEN", type: "ours", reason: "Only 3,474 params, scores 64 words in 0.018 ms natively in TFLite. Increases Flow Zone adherence by +15.09% and raises 72h solid mastery from 0.00 to 1.29 words." },
        { id: "sm2_shuffle", name: "Rule Shuffle-Bag (Engine A) / Anki SM-2", tag: "NO GLOBAL θ", type: "warn", reason: "Shuffle-Bag leaves 42.26% of turns too hard; SM-2 schedules words in isolation without estimating unseen word probabilities or tracking cross-modality response time." },
        { id: "xgb_lstm", name: "XGBoost / Deep LSTM / Cloud Server ML", tag: "DEPLOY COST", type: "reject", reason: "XGBoost is not natively supported by stock Android TFLite (needs extra C++ NDK binaries); LSTM suffers cold-start lag; Cloud ML breaks offline play." }
      ],
      zh: [
        { id: "ours_cat", name: "轻量 MLP + 调度策略封装 (16.18 KB)", tag: "本方案", type: "ours", reason: "仅 3,474 参数，原生 TFLite 0.018 ms 批量评分 64 词；心流区提升 +15.09%，72 小时牢记词数达 1.29。" },
        { id: "sm2_shuffle", name: "固定洗牌 (Engine A) / Anki SM-2", tag: "缺少全局估计", type: "warn", reason: "洗牌导致 42.26% 过难；SM-2 仅逐词孤立调度，无法推断未见新词概率，也忽略作答耗时（毫秒）。" },
        { id: "xgb_lstm", name: "XGBoost / 深度 LSTM / 服务端推荐", tag: "部署受阻", type: "reject", reason: "XGBoost 无法直接运行于标准安卓 TFLite；LSTM 在短会话冷启动慢；云端推理无法离线战斗。" }
      ]
    }
  }
};
