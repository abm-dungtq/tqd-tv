package com.tqd.kidsphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Zero-dependency Grade-3 quiz generator:
 * - Procedural infinite Grade-3 Math (numeric keypad input — prevents 25% random guessing).
 * - Curated Grade-3 English, Vietnamese, and Science/Logic banks with shuffled choices.
 */
public final class Grade3QuizEngine {

    public static final class Question {
        public final String prompt;
        public final boolean numericInput;
        public final String numericAnswer;
        public final String[] choices;
        public final int correctIndex;
        public final String explanation;

        public Question(
                String prompt,
                boolean numericInput,
                String numericAnswer,
                String[] choices,
                int correctIndex,
                String explanation
        ) {
            this.prompt = prompt;
            this.numericInput = numericInput;
            this.numericAnswer = numericAnswer;
            this.choices = choices;
            this.correctIndex = correctIndex;
            this.explanation = explanation;
        }
    }

    private static final Random RNG = new Random();

    private Grade3QuizEngine() {}

    public static List<Question> generate(String subject, int grade, int count) {
        if ("english".equals(subject)) return pickBank(ENGLISH_BANK, count);
        if ("vietnamese".equals(subject)) return pickBank(VIETNAMESE_BANK, count);
        if ("science".equals(subject)) return pickBank(SCIENCE_BANK, count);
        return generateMathQuestions(count, grade);
    }

    private static List<Question> generateMathQuestions(int count, int grade) {
        List<Question> out = new ArrayList<>();
        int g = Math.max(1, Math.min(9, grade));
        for (int i = 0; i < count; i++) {
            int kind = i % 7;
            if (g <= 2) {
                int a = 12 + RNG.nextInt(70);
                int b = 10 + RNG.nextInt(50);
                if (i % 2 == 0) {
                    out.add(mathQ(a + " + " + b + " = ?", a + b, a + " + " + b + " = " + (a + b)));
                } else {
                    int big = Math.max(a, b) + 15;
                    int small = Math.min(a, b);
                    out.add(mathQ(big + " - " + small + " = ?", big - small, big + " - " + small + " = " + (big - small)));
                }
                continue;
            }
            switch (kind) {
                case 0: { // Multiplication table 6..9
                    int a = 6 + RNG.nextInt(4);
                    int b = 3 + RNG.nextInt(8);
                    out.add(mathQ(a + " × " + b + " = ?", a * b, "Bảng nhân " + a + ": " + a + " × " + b + " = " + (a * b)));
                    break;
                }
                case 1: { // Division table 6..9
                    int divisor = 6 + RNG.nextInt(4);
                    int quotient = 3 + RNG.nextInt(8);
                    int dividend = divisor * quotient;
                    out.add(mathQ(dividend + " : " + divisor + " = ?", quotient, dividend + " : " + divisor + " = " + quotient));
                    break;
                }
                case 2: { // 4-digit addition / subtraction
                    if (RNG.nextBoolean()) {
                        int a = 1200 + RNG.nextInt(4500);
                        int b = 1100 + RNG.nextInt(3200);
                        out.add(mathQ(a + " + " + b + " = ?", a + b, a + " + " + b + " = " + (a + b)));
                    } else {
                        int a = 4500 + RNG.nextInt(4500);
                        int b = 1200 + RNG.nextInt(3100);
                        out.add(mathQ(a + " - " + b + " = ?", a - b, a + " - " + b + " = " + (a - b)));
                    }
                    break;
                }
                case 3: { // Order of operations: a + b x c
                    int a = 12 + RNG.nextInt(40);
                    int b = 4 + RNG.nextInt(6);
                    int c = 3 + RNG.nextInt(7);
                    int ans = a + b * c;
                    out.add(mathQ(
                            "Tính giá trị: " + a + " + " + b + " × " + c + " = ?",
                            ans,
                            "Nhân chia trước, cộng trừ sau: " + b + " × " + c + " = " + (b * c) + ", rồi " + a + " + " + (b * c) + " = " + ans
                    ));
                    break;
                }
                case 4: { // Find x
                    int divisor = 4 + RNG.nextInt(6);
                    int x = 5 + RNG.nextInt(14);
                    int prod = divisor * x;
                    out.add(mathQ(
                            "Tìm x biết: x × " + divisor + " = " + prod,
                            x,
                            "x = " + prod + " : " + divisor + " = " + x
                    ));
                    break;
                }
                case 5: { // Unit conversion m/cm/dm, kg/g, hours/minutes
                    int pick = RNG.nextInt(3);
                    if (pick == 0) {
                        int m = 2 + RNG.nextInt(8);
                        int cm = 5 + RNG.nextInt(85);
                        int ans = m * 100 + cm;
                        out.add(mathQ("Đổi đơn vị: " + m + "m " + cm + "cm = ? cm", ans, "1m = 100cm nên " + m + "m " + cm + "cm = " + ans + "cm"));
                    } else if (pick == 1) {
                        int kg = 1 + RNG.nextInt(5);
                        int grams = (1 + RNG.nextInt(9)) * 50;
                        int ans = kg * 1000 + grams;
                        out.add(mathQ("Đổi đơn vị: " + kg + "kg " + grams + "g = ? g", ans, "1kg = 1000g nên đáp án là " + ans + "g"));
                    } else {
                        int h = 1 + RNG.nextInt(3);
                        int m = 10 + RNG.nextInt(40);
                        int ans = h * 60 + m;
                        out.add(mathQ("Đổi thời gian: " + h + " giờ " + m + " phút = ? phút", ans, "1 giờ = 60 phút nên " + h + "×60 + " + m + " = " + ans + " phút"));
                    }
                    break;
                }
                default: { // Perimeter / Area of rectangle or square
                    if (RNG.nextBoolean()) {
                        int w = 4 + RNG.nextInt(7);
                        int l = w + 3 + RNG.nextInt(6);
                        int per = (l + w) * 2;
                        out.add(mathQ(
                                "Hình chữ nhật dài " + l + "cm, rộng " + w + "cm. Chu vi bằng ? cm",
                                per,
                                "Chu vi = (" + l + " + " + w + ") × 2 = " + per + "cm"
                        ));
                    } else {
                        int side = 5 + RNG.nextInt(8);
                        int area = side * side;
                        out.add(mathQ(
                                "Hình vuông cạnh " + side + "cm. Diện tích bằng ? cm²",
                                area,
                                "Diện tích hình vuông = " + side + " × " + side + " = " + area + " cm²"
                        ));
                    }
                    break;
                }
            }
        }
        return out;
    }

    private static Question mathQ(String prompt, int answer, String explanation) {
        return new Question(prompt, true, String.valueOf(answer), null, -1, explanation);
    }

    private static List<Question> pickBank(String[][] bank, int count) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < bank.length; i++) indices.add(i);
        Collections.shuffle(indices, RNG);

        List<Question> out = new ArrayList<>();
        int lim = Math.min(count, indices.size());
        for (int i = 0; i < lim; i++) {
            String[] row = bank[indices.get(i)];
            String prompt = row[0];
            String correct = row[1];
            List<String> opts = new ArrayList<>();
            opts.add(row[1]);
            opts.add(row[2]);
            opts.add(row[3]);
            opts.add(row[4]);
            Collections.shuffle(opts, RNG);
            int cIdx = opts.indexOf(correct);
            String exp = row.length > 5 ? row[5] : ("Đáp án đúng: " + correct);
            out.add(new Question(prompt, false, "", opts.toArray(new String[0]), cIdx, exp));
        }
        return out;
    }

    // Format: {prompt, correct, wrong1, wrong2, wrong3, explanation}
    private static final String[][] ENGLISH_BANK = {
            {"\"Good morning\" có nghĩa là gì?", "Chào buổi sáng", "Chào buổi tối", "Tạm biệt", "Chúc ngủ ngon", "Good morning = Chào buổi sáng."},
            {"Chọn từ tiếng Anh chỉ \"Thư viện\":", "Library", "Kitchen", "Bedroom", "Garden", "Library = Thư viện."},
            {"\"How old are you?\" dùng để hỏi gì?", "Hỏi tuổi", "Hỏi tên", "Hỏi quê quán", "Hỏi giờ", "How old are you? = Bạn bao nhiêu tuổi?"},
            {"Số \"18\" viết bằng tiếng Anh là:", "Eighteen", "Eighty", "Eight", "Eightteen", "18 = Eighteen."},
            {"Từ nào chỉ môn \"Toán học\"?", "Maths", "Music", "Art", "History", "Maths = Môn Toán."},
            {"\"This is my pencil case.\" — Pencil case là gì?", "Hộp bút", "Cặp sách", "Thước kẻ", "Tẩy chì", "Pencil case = Hộp đựng bút."},
            {"Điền từ đúng: \"What ___ your name?\"", "is", "are", "am", "do", "What is your name? (chủ ngữ số ít dùng 'is')."},
            {"\"Father\" và \"Mother\" gọi chung là:", "Parents", "Friends", "Teachers", "Brothers", "Parents = Bố mẹ."},
            {"Động từ \"Read a book\" nghĩa là:", "Đọc sách", "Viết bài", "Nghe nhạc", "Vẽ tranh", "Read a book = Đọc sách."},
            {"Từ nào chỉ màu \"Xanh lá cây\"?", "Green", "Blue", "Yellow", "Purple", "Green = Xanh lá cây."},
            {"\"Play chess\" là hoạt động gì?", "Chơi cờ vua", "Chơi đá bóng", "Bơi lội", "Nhảy dây", "Chess = Cờ vua."},
            {"Ngày \"Thứ Tư\" trong tiếng Anh là:", "Wednesday", "Tuesday", "Thursday", "Saturday", "Wednesday = Thứ Tư."},
            {"Điền từ: \"I ___ nine years old.\"", "am", "is", "are", "be", "I đi với động từ to-be 'am'."},
            {"\"Kitchen\" là phòng nào trong nhà?", "Phòng bếp", "Phòng ngủ", "Phòng tắm", "Phòng khách", "Kitchen = Nhà bếp."},
            {"\"Stand up\" có nghĩa là:", "Đứng lên", "Ngồi xuống", "Mở sách ra", "Đi ra ngoài", "Stand up = Đứng lên; Sit down = Ngồi xuống."},
            {"Con vật nào là \"Elephant\"?", "Con voi", "Con hổ", "Con khỉ", "Con hươu cao cổ", "Elephant = Con voi."},
            {"\"Sunny\" miêu tả thời tiết thế nào?", "Trời nắng", "Trời mưa", "Trời có gió", "Trời nhiều mây", "Sunny = Nắng."},
            {"Chọn câu hỏi \"Bạn thích màu gì?\":", "What colour do you like?", "What time is it?", "Where are you from?", "Who is that?", "What colour do you like? = Bạn thích màu gì?"},
            {"Từ trái nghĩa với \"Big\" (to lớn) là:", "Small", "Tall", "Long", "Fast", "Big (to) >< Small (nhỏ)."},
            {"\"School bag\" nghĩa là gì?", "Cặp sách", "Bàn học", "Bảng đen", "Ghế ngồi", "School bag = Cặp đi học."},
            {"\"I have two ___\" (tôi có 2 quả táo):", "apples", "apple", "an apple", "appless", "Số nhiều đếm được dùng 'apples'."},
            {"\"Brush my teeth\" nghĩa là:", "Đánh răng", "Rửa mặt", "Ăn sáng", "Đi ngủ", "Brush teeth = Đánh răng."},
            {"Tháng 9 tiếng Anh là:", "September", "October", "November", "August", "September = Tháng Chín."},
            {"\"Can you swim? — Yes, I ___\"", "can", "do", "am", "is", "Câu hỏi bắt đầu bằng Can thì trả lời bằng can/can't."},
            {"Từ nào KHÔNG thuộc nhóm đồ dùng học tập?", "Banana", "Ruler", "Eraser", "Notebook", "Banana là quả chuối, không phải đồ dùng học tập."}
    };

    private static final String[][] VIETNAMESE_BANK = {
            {"Chọn từ viết ĐÚNG chính tả:", "Tranh giành", "Chanh giành", "Tranh dành", "Chanh dành", "'Tranh giành' viết bằng tr và gi."},
            {"Từ nào viết ĐÚNG chính tả?", "Sạch sẽ", "Xạch sẽ", "Sạch xẽ", "Xạch xẽ", "'Sạch sẽ' viết cả hai tiếng với âm s."},
            {"Từ nào viết ĐÚNG chính tả?", "Lòng lợn", "Nòng lợn", "Lòng nợn", "Nòng nợn", "'Lòng lợn' viết với âm l."},
            {"Từ nào viết ĐÚNG chính tả?", "Dòng sông", "Ròng sông", "Giòng sông", "Dòng xông", "'Dòng sông' viết là d và s."},
            {"Tìm từ trái nghĩa với \"Siêng năng\":", "Lười biếng", "Chăm chỉ", "Cần cù", "Nhanh nhẹn", "Siêng năng >< Lười biếng."},
            {"Tìm từ đồng nghĩa với \"Dũng cảm\":", "Gan dạ", "Nhút nhát", "Yếu đuối", "Hiền lành", "Dũng cảm đồng nghĩa với gan dạ, can đảm."},
            {"Câu \"Mặt trời đỏ rực như hòn lửa\" dùng biện pháp gì?", "So sánh", "Nhân hóa", "Liệt kê", "Câu hỏi", "Có từ 'như' so sánh mặt trời với hòn lửa."},
            {"Từ \"ngoan ngoãn\" thuộc loại từ nào?", "Từ chỉ đặc điểm (tính từ)", "Từ chỉ sự vật (danh từ)", "Từ chỉ hoạt động (động từ)", "Từ chỉ số lượng", "Ngoan ngoãn chỉ tính chất, đặc điểm."},
            {"Dấu câu nào đặt cuối câu hỏi?", "Dấu chấm hỏi (?)", "Dấu chấm (.)", "Dấu phẩy (,)", "Dấu hai chấm (:)", "Câu hỏi kết thúc bằng dấu chấm hỏi (?)."},
            {"Trong câu \"Bé Na đang học bài\", bộ phận trả lời \"làm gì?\" là:", "đang học bài", "Bé Na", "học", "bài", "'đang học bài' trả lời cho câu hỏi Làm gì?."},
            {"Từ nào viết ĐÚNG dấu hỏi/ngã?", "Nghỉ ngơi", "Nghĩ ngơi", "Ngỉ ngơi", "Nghị ngơi", "Nghỉ ngơi viết là dấu hỏi."},
            {"Từ nào viết ĐÚNG dấu hỏi/ngã?", "Suy nghĩ", "Suy nghỉ", "Xuy nghĩ", "Suy ngĩ", "Suy nghĩ viết là dấu ngã."},
            {"Thành ngữ nào khuyên ta chăm chỉ rèn luyện?", "Có công mài sắt, có ngày nên kim", "Nước chảy đá mòn", "Đẽo cày giữa đường", "Cưỡi ngựa xem hoa", "'Có công mài sắt, có ngày nên kim' khuyên kiên trì."},
            {"Nhóm từ nào toàn là từ chỉ hoạt động?", "Chạy, nhảy, đọc, viết", "Bàn, ghế, sách, vở", "Xanh, đỏ, tím, vàng", "Cao, thấp, béo, gầy", "Chạy, nhảy, đọc, viết đều là động từ chỉ hoạt động."},
            {"Chọn từ thích hợp: \"Chim hót ___ trên cành cây.\"", "líu lo", "rì rào", "ào ào", "lộp độp", "Tiếng chim hót thường tả là 'líu lo'."},
            {"Từ nào viết ĐÚNG chính tả?", "Giữ gìn", "Dữ dìn", "Rữ rìn", "Giữ dìn", "'Giữ gìn' viết với gi."},
            {"Câu nào là câu kiểu \"Ai thế nào?\"?", "Bông hoa hồng rất thơm.", "Em đang quét nhà.", "Mẹ em là bác sĩ.", "Bố đi làm từ sáng.", "'rất thơm' nêu đặc điểm -> kiểu Ai thế nào?."},
            {"Chọn từ viết ĐÚNG:", "Xuất sắc", "Suất sắc", "Xuất xắc", "Suất xắc", "'Xuất sắc' viết x trước, s sau."},
            {"Từ nào viết ĐÚNG:", "Chăm chú", "Trăm chú", "Chăm trú", "Trăm trú", "'Chăm chú' viết bằng ch."},
            {"Điền vần đúng vào chỗ trống: \"Quả bưởi tròn tr___\"", "ĩnh", "ỉnh", "ỉng", "ĩng", "Tròn trĩnh (thanh ngã)."},
            {"Bộ phận trả lời câu hỏi \"Ở đâu?\" trong câu \"Cá bơi dưới hồ\" là:", "dưới hồ", "Cá", "bơi", "Cá bơi", "'dưới hồ' chỉ nơi chốn."},
            {"Từ nào chỉ tình cảm gia đình?", "Yêu thương", "Bàn ghế", "Cây bàng", "Đạp xe", "Yêu thương là từ chỉ tình cảm."},
            {"\"Anh em như thể ___\" — điền tiếp câu ca dao:", "chân tay", "cơm áo", "bạn bè", "chim trời", "Anh em như thể chân tay."},
            {"Từ nào viết SAI chính tả?", "Trân thật", "Chân thật", "Trung thực", "Chăm chỉ", "Đúng phải là 'Chân thật'."},
            {"Câu \"Trời ơi, đẹp quá!\" là loại câu gì?", "Câu cảm", "Câu hỏi", "Câu kể", "Câu khiến", "Dùng bộc lộ cảm xúc với dấu chấm than."}
    };

    private static final String[][] SCIENCE_BANK = {
            {"Quy tắc 20-20-20 bảo vệ mắt khuyên ta làm gì sau mỗi 20 phút?", "Nhìn xa 6 mét trong 20 giây", "Tắt đèn và ngủ 20 phút", "Nhìn sát màn hình 20 giây", "Uống 20 ngụm nước", "Sau 20 phút nhìn màn hình, hãy nhìn xa ~6m trong 20 giây."},
            {"Cơ quan nào bơm máu đi khắp cơ thể?", "Tim", "Phổi", "Dạ dày", "Thận", "Tim co bóp bơm máu tuần hoàn khắp cơ thể."},
            {"Bộ phận nào của cơ thể giúp ta hít thở trao đổi khí?", "Phổi", "Gan", "Tim", "Ruột non", "Phổi thực hiện hô hấp lấy oxy và thải khí cacbonic."},
            {"Nước sôi ở nhiệt độ bao nhiêu độ C (ở áp suất thường)?", "100°C", "0°C", "50°C", "37°C", "Nước đóng băng ở 0°C và sôi ở 100°C."},
            {"Thân nhiệt bình thường của người khỏe mạnh khoảng bao nhiêu?", "37°C", "25°C", "42°C", "10°C", "Nhiệt độ cơ thể người bình thường khoảng 36.5°C – 37°C."},
            {"Hành tinh nào gần Mặt Trời nhất?", "Sao Thủy", "Trái Đất", "Sao Hỏa", "Sao Mộc", "Thứ tự từ Mặt Trời: Sao Thủy, Sao Kim, Trái Đất, Sao Hỏa..."},
            {"Trong cờ vua, quân nào chỉ đi được theo đường chéo?", "Quân Tượng", "Quân Xe", "Quân Mã", "Quân Tốt", "Quân Tượng (Bishop) di chuyển theo đường chéo."},
            {"Trong cờ vua, quân nào đi theo hình chữ L?", "Quân Mã", "Quân Hậu", "Quân Tượng", "Quân Vua", "Quân Mã (Knight) đi chữ L và nhảy qua đầu quân khác."},
            {"Cây xanh quang hợp vào ban ngày hấp thụ khí nào và thải ra khí nào?", "Hút CO₂, thải Oxy (O₂)", "Hút Oxy, thải Nitơ", "Hút Oxy, thải CO₂", "Chỉ hút nước", "Cây xanh quang hợp hấp thụ CO₂ và giải phóng Oxy giúp không khí trong lành."},
            {"1 năm thường (không phải năm nhuận) có bao nhiêu ngày?", "365 ngày", "366 ngày", "360 ngày", "356 ngày", "Năm thường có 365 ngày; năm nhuận có 366 ngày."},
            {"Vật nào sau đây dẫn điện?", "Dây đồng", "Thanh gỗ khô", "Ống nhựa", "Thước thủy tinh", "Kim loại như đồng, nhôm, sắt dẫn điện; gỗ khô và nhựa cách điện."},
            {"Đâu là thói quen an toàn khi dùng điện thoại / máy tính?", "Không vừa sạc vừa chơi, ngồi thẳng lưng", "Đặt sát mắt trong phòng tối", "Vừa tắm vừa cầm điện thoại sạc", "Dùng liên tục 4 tiếng không nghỉ", "Không vừa sạc vừa chơi và giữ khoảng cách an toàn cho mắt."},
            {"Loài vật nào là động vật có vú (đẻ con và nuôi con bằng sữa)?", "Cá heo", "Cá chép", "Chim sẻ", "Rùa biển", "Cá heo sống dưới nước nhưng là động vật có vú."},
            {"Đỉnh núi nào cao nhất Việt Nam?", "Fansipan", "Bà Đen", "Bạch Mã", "Langbiang", "Đỉnh Fansipan (3.143m) là nóc nhà Đông Dương."},
            {"Ngày Quốc khánh nước Việt Nam là ngày nào?", "2 tháng 9", "30 tháng 4", "19 tháng 5", "1 tháng 5", "Ngày 2/9/1945 Bác Hồ đọc Tuyên ngôn Độc lập."},
            {"Khi thấy người lạ trên mạng hỏi địa chỉ nhà và mật khẩu, con cần làm gì?", "Không trả lời và báo ngay cho bố mẹ", "Nhắn cho họ biết cho lịch sự", "Gửi ảnh chụp nhà cho họ", "Bấm vào link lạ họ gửi", "Tuyệt đối bảo mật thông tin cá nhân và báo bố mẹ ngay."},
            {"Vitamin nào có nhiều trong cam, chanh giúp tăng sức đề kháng?", "Vitamin C", "Vitamin D", "Vitamin K", "Vitamin B12", "Cam, chanh, bưởi giàu Vitamin C."},
            {"Châu lục nào có diện tích lớn nhất trên Trái Đất?", "Châu Á", "Châu Âu", "Châu Phi", "Châu Mỹ", "Châu Á là châu lục lớn và đông dân nhất thế giới."},
            {"Trong giao thông, đèn vàng nhấp nháy hoặc chuẩn bị chuyển đỏ báo hiệu gì?", "Giảm tốc độ và dừng lại trước vạch", "Tăng ga vượt nhanh", "Bấm còi liên tục", "Rẽ trái ngay", "Thấy đèn vàng cần giảm tốc độ, chú ý quan sát và dừng an toàn."},
            {"Nên đánh răng tối thiểu mấy lần mỗi ngày để bảo vệ răng?", "2 lần (sáng sau ngủ dậy và tối trước khi ngủ)", "1 tuần 1 lần", "Chỉ khi đau răng", "Không cần đánh", "Đánh răng ít nhất 2 lần/ngày giúp ngăn ngừa sâu răng."},
            {"Bắc cực nam châm hút cực nào của nam châm khác?", "Cực Nam", "Cực Bắc", "Không hút nhau", "Chỉ hút nhựa", "Hai cực khác tên hút nhau, cùng tên đẩy nhau."},
            {"Âm thanh KHÔNG truyền được qua môi trường nào?", "Chân không (ngoài vũ trụ)", "Không khí", "Nước", "Thanh gỗ", "Âm thanh cần môi trường vật chất để truyền, không truyền qua chân không."},
            {"Rác hữu cơ (vỏ hoa quả, thức ăn thừa) nên bỏ vào thùng phân loại màu nào thường thấy?", "Thùng rác hữu cơ / màu xanh lá", "Thùng pin độc hại", "Xả xuống cống", "Đốt trong phòng", "Rác hữu cơ tách riêng để ủ phân vi sinh, không lẫn pin độc hại."},
            {"Con gì có 6 chân, biết thụ phấn cho hoa và làm mật?", "Con ong", "Con nhện", "Con cua", "Con rết", "Ong là côn trùng 6 chân thụ phấn và làm mật."},
            {"Trái Đất quay một vòng quanh trục của mình mất bao lâu?", "24 giờ (1 ngày đêm)", "365 ngày", "7 ngày", "12 giờ", "Trái Đất tự quay quanh trục hết 24 giờ tạo ra ngày và đêm."}
    };
}
