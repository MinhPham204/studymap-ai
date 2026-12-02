# Roadmap AI service — rules cho B

- Đọc `../AGENTS.md`, `../docs/codex/TEAM_B.md` và task/change được giao khi có repo tổng. Không tự triển khai chỉ từ một yêu cầu proposal.
- Theo Java/Spring AI và các executor/handler hiện có; kiểm tra tích hợp thực tế trước khi tạo pipeline mới.
- B sở hữu sinh knowledge check; A review nguồn/version, C review quyền và tác động kết quả học.
- Đầu vào phải gắn node và revision/phiên bản nguồn, loại nội dung, độ khó và người có quyền. Không chỉ dùng tên chủ đề thay nội dung bài học.
- Hỗ trợ MCQ, True/False, Short Answer, flashcard theo task; kiểm tra đáp án, giải thích, nguồn và schema đầu ra.
- Xử lý node rỗng, nguồn đổi trong lúc sinh, timeout/provider error và kết quả sai schema. Không lưu lỗi như câu hỏi hợp lệ.
- Kết quả sinh là bản cần review/edit; không tự approve/publish hoặc tự gắn bắt buộc. Assessment chính thức và kết quả học dùng module learning hiện hữu trong `roadmap-service`.
- Short Answer grading dùng AI semantic theo D03 đã xác nhận: so đáp án mẫu sau chuẩn hóa trước; câu khác được chấm nhị phân. Chấp nhận câu có ít nhất một ý đúng có ý nghĩa, liên quan trực tiếp dù chưa đầy đủ; đáp án mẫu là tham chiếu, không phải checklist. Correct nhận toàn bộ points, Incorrect nhận 0; chỉ sai lầm nghiêm trọng làm sai lệch kiến thức cốt lõi mới khiến câu mixed bị chấm sai. Feedback ghi nhận ý đúng và gợi ý phần thiếu, nhất quán với kết quả. Giữ chính sách AI Credit đã chốt và không tự thay giá; cờ bắt buộc theo D02.
- Giữ phân biệt dữ liệu AI sở hữu với nguồn roadmap. Không coi bản sao MongoDB của AI luôn đồng bộ; proposal phải nêu cách lấy nguồn mới nhất đúng quyền. Không tự chạy script sao chép DB vào môi trường thật.
- Không ghi API key/token/nội dung riêng tư vào log hoặc prompt kiểm thử công khai.
- Unit/contract test dùng phản hồi AI giả lập có kiểm soát; provider thật chạy riêng khi môi trường/tác vụ cho phép và báo rõ chi phí/phụ thuộc thực tế nếu phát sinh.
- Trong service, dùng `./mvnw.cmd test` hoặc chọn lớp test phù hợp. Context/integration test có thể cần MongoDB, PostgreSQL/pgvector, Redis, RabbitMQ và provider; xác nhận môi trường thử trước.
