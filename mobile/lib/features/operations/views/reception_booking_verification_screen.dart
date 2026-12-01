import 'dart:async';

import 'package:flutter/material.dart';

import '../services/mobile_operations_api.dart';

class ReceptionBookingVerificationScreen extends StatefulWidget {
  const ReceptionBookingVerificationScreen({
    super.key,
    required this.api,
    required this.booking,
  });

  final MobileOperationsApi api;
  final Map<String, dynamic> booking;

  @override
  State<ReceptionBookingVerificationScreen> createState() =>
      _ReceptionBookingVerificationScreenState();
}

class _ReceptionBookingVerificationScreenState
    extends State<ReceptionBookingVerificationScreen> {
  late Map<String, dynamic> _booking;
  late final TextEditingController _name;
  final _document = TextEditingController();
  final _nationality = TextEditingController(text: 'Việt Nam');
  final _reason = TextEditingController();
  DateTime? _dob;
  Timer? _refreshTimer;
  bool _syncing = false;
  bool _savingVerification = false;
  bool _assigningRoom = false;

  int get _bookingId => int.tryParse('${_booking['bookingId'] ?? ''}') ?? 0;
  int get _guestCount => (int.tryParse('${_booking['guestCount'] ?? ''}') ?? 1)
      .clamp(1, 20)
      .toInt();
  int get _verifiedCount =>
      (int.tryParse('${_booking['verifiedGuestCount'] ?? ''}') ?? 0)
          .clamp(0, _guestCount)
          .toInt();
  bool get _isVerified =>
      _booking['identityVerified'] == true || _verifiedCount >= _guestCount;

  @override
  void initState() {
    super.initState();
    _booking = Map<String, dynamic>.from(widget.booking);
    _name = TextEditingController(text: '${_booking['customerName'] ?? ''}');
    _refreshTimer = Timer.periodic(
      const Duration(seconds: 3),
      (_) => _refreshBooking(),
    );
    _refreshBooking();
  }

  @override
  void dispose() {
    _refreshTimer?.cancel();
    _name.dispose();
    _document.dispose();
    _nationality.dispose();
    _reason.dispose();
    super.dispose();
  }

  Future<void> _refreshBooking({bool showError = false}) async {
    if (_syncing || _bookingId <= 0 || !mounted) return;
    _syncing = true;
    try {
      final bookings = await widget.api.getReceptionBookings(active: false);
      if (!mounted) return;
      final latest = bookings.where(
        (item) => '${item['bookingId']}' == '$_bookingId',
      );
      if (latest.isNotEmpty) {
        setState(() => _booking = Map<String, dynamic>.from(latest.first));
      }
    } catch (error) {
      if (showError && mounted) {
        _showMessage(_errorMessage(error), error: true);
      }
    } finally {
      _syncing = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final invoice = _booking['invoice'] is Map
        ? Map<String, dynamic>.from(_booking['invoice'] as Map)
        : const <String, dynamic>{};
    final progress = _guestCount == 0 ? 0.0 : _verifiedCount / _guestCount;

    return Scaffold(
      appBar: AppBar(
        title: const Text('Xác thực ngoại lệ'),
        actions: [
          IconButton(
            tooltip: 'Đồng bộ tiến độ',
            onPressed: () => _refreshBooking(showError: true),
            icon: const Icon(Icons.refresh_rounded),
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: () => _refreshBooking(showError: true),
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            _bookingSummary(invoice),
            const SizedBox(height: 12),
            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        const Icon(Icons.fact_check_outlined),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            'Xác thực danh tính',
                            style: Theme.of(context).textTheme.titleMedium
                                ?.copyWith(fontWeight: FontWeight.bold),
                          ),
                        ),
                        Text('$_verifiedCount/$_guestCount'),
                      ],
                    ),
                    const SizedBox(height: 12),
                    LinearProgressIndicator(value: progress),
                    const SizedBox(height: 12),
                    Text(
                      _isVerified
                          ? 'Đã xác thực đủ khách. Có thể tiếp tục gán phòng.'
                          : 'Khách có thể xác thực trên ứng dụng; tiến độ sẽ tự đồng bộ. Nếu chưa xác thực được, nhân viên có thể ghi nhận tại quầy.',
                    ),
                    const SizedBox(height: 12),
                    ...List.generate(
                      _guestCount,
                      (index) => ListTile(
                        dense: true,
                        contentPadding: EdgeInsets.zero,
                        leading: Icon(
                          index < _verifiedCount
                              ? Icons.check_circle
                              : Icons.radio_button_unchecked,
                          color: index < _verifiedCount
                              ? Colors.green
                              : Colors.blueGrey,
                        ),
                        title: Text('Khách ${index + 1}'),
                        trailing: Text(
                          index < _verifiedCount
                              ? 'Đã xác thực'
                              : 'Chờ xác thực',
                          style: TextStyle(
                            color: index < _verifiedCount
                                ? Colors.green
                                : Colors.blueGrey,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
            if (!_isVerified) ...[
              const SizedBox(height: 12),
              _manualVerificationForm(),
            ] else ...[
              const SizedBox(height: 12),
              FilledButton.icon(
                onPressed: _assigningRoom ? null : _assignRoom,
                icon: _assigningRoom
                    ? const SizedBox.square(
                        dimension: 18,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.meeting_room_outlined),
                label: const Text('Chọn phòng và duyệt nhận'),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _bookingSummary(Map<String, dynamic> invoice) {
    final payment = invoice['isPaid'] == true
        ? 'Đã thanh toán'
        : '${invoice['payMethod'] ?? 'Chưa thanh toán'}';
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    '${_booking['customerName'] ?? 'Khách hàng'} · #$_bookingId',
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                ),
                _SourceBadge(source: _sourceLabel(_booking['bookingSource'])),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              '${_booking['roomType'] ?? 'Chưa phân loại'} · ${_booking['roomName'] ?? 'Chưa xếp phòng'}',
            ),
            Text(
              '${_formatDate(_booking['expectedIn'])} → ${_formatDate(_booking['expectedOut'])}',
            ),
            if ('${_booking['phone'] ?? ''}'.isNotEmpty)
              Text('Điện thoại: ${_booking['phone']}'),
            Text('Thanh toán: $payment'),
            const SizedBox(height: 8),
            const Text(
              'Luồng chính là xác thực AI/NFC. Chỉ ghi nhận thủ công khi khách không thể hoàn tất luồng này.',
              style: TextStyle(color: Colors.blueGrey),
            ),
          ],
        ),
      ),
    );
  }

  Widget _manualVerificationForm() {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              'Xác thực ngoại lệ tại quầy · Khách ${_verifiedCount + 1}/$_guestCount',
              style: Theme.of(
                context,
              ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.bold),
            ),
            const SizedBox(height: 6),
            const Text(
              'Chỉ dùng khi khách không thể hoàn tất xác thực AI/NFC. Bắt buộc nêu rõ lý do; thông tin được lưu cùng hồ sơ đặt phòng.',
            ),
            const SizedBox(height: 14),
            TextField(
              controller: _name,
              textCapitalization: TextCapitalization.words,
              maxLength: 100,
              decoration: const InputDecoration(
                labelText: 'Họ và tên *',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _document,
              textCapitalization: TextCapitalization.characters,
              maxLength: 30,
              decoration: const InputDecoration(
                labelText: 'Số hộ chiếu/giấy tờ *',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _nationality,
              maxLength: 60,
              decoration: const InputDecoration(
                labelText: 'Quốc tịch *',
                border: OutlineInputBorder(),
              ),
            ),
            ListTile(
              contentPadding: EdgeInsets.zero,
              leading: const Icon(Icons.calendar_month),
              title: const Text('Ngày sinh'),
              subtitle: Text(
                _dob == null ? 'Không bắt buộc' : _formatDate(_dob),
              ),
              trailing: _dob == null
                  ? null
                  : IconButton(
                      tooltip: 'Xóa ngày sinh',
                      onPressed: () => setState(() => _dob = null),
                      icon: const Icon(Icons.close),
                    ),
              onTap: _selectDob,
            ),
            TextField(
              controller: _reason,
              maxLength: 300,
              maxLines: 2,
              decoration: const InputDecoration(
                labelText: 'Lý do ngoại lệ *',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 8),
            FilledButton.icon(
              onPressed: _savingVerification ? null : _submitManualVerification,
              icon: _savingVerification
                  ? const SizedBox.square(
                      dimension: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.verified_user_outlined),
              label: const Text('Lưu xác thực khách'),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _selectDob() async {
    final selected = await showDatePicker(
      context: context,
      initialDate: _dob ?? DateTime(1990),
      firstDate: DateTime(1900),
      lastDate: DateTime.now(),
    );
    if (selected != null && mounted) setState(() => _dob = selected);
  }

  Future<void> _submitManualVerification() async {
    final name = _name.text.trim();
    final document = _document.text.trim();
    final nationality = _nationality.text.trim();
    final reason = _reason.text.trim();
    if (_bookingId <= 0 ||
        name.length < 2 ||
        !RegExp(r'^[A-Za-z0-9.-]{4,30}$').hasMatch(document) ||
        nationality.isEmpty ||
        reason.isEmpty) {
      _showMessage(
        'Kiểm tra lại họ tên, giấy tờ, quốc tịch và lý do.',
        error: true,
      );
      return;
    }

    setState(() => _savingVerification = true);
    try {
      final result = await widget.api.submitManualVerification(
        _bookingId,
        guestIndex: _verifiedCount,
        fullName: name,
        documentNumber: document,
        nationality: nationality,
        dob: _dob,
        reason: reason,
      );
      if (!mounted) return;
      setState(() => _booking = {..._booking, ...result});
      _document.clear();
      _reason.clear();
      _dob = null;
      if (_verifiedCount < _guestCount) _name.clear();
      _showMessage('Đã lưu xác thực khách.');
      await _refreshBooking();
    } catch (error) {
      if (mounted) _showMessage(_errorMessage(error), error: true);
    } finally {
      if (mounted) setState(() => _savingVerification = false);
    }
  }

  Future<void> _assignRoom() async {
    if (_bookingId <= 0) return;
    setState(() => _assigningRoom = true);
    try {
      final rooms = await widget.api.getAvailableRooms(_bookingId);
      if (!mounted) return;
      if (rooms.isEmpty) {
        _showMessage(
          'Không có phòng đúng loại còn trống trong thời gian đã đặt.',
          error: true,
        );
        return;
      }
      int? selected = int.tryParse('${rooms.first['id']}');
      final accepted = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => StatefulBuilder(
          builder: (context, setDialogState) => AlertDialog(
            title: const Text('Gán phòng cho khách'),
            content: DropdownButtonFormField<int>(
              initialValue: selected,
              decoration: const InputDecoration(
                labelText: 'Phòng phù hợp',
                border: OutlineInputBorder(),
              ),
              items: rooms
                  .map(
                    (room) => DropdownMenuItem<int>(
                      value: int.tryParse('${room['id']}'),
                      child: Text(
                        '${room['name']} · ${room['roomType']} · '
                        '${_money(room['price'])}'
                        '${_direction(room['viewDirection'])}',
                      ),
                    ),
                  )
                  .toList(),
              onChanged: (value) => setDialogState(() => selected = value),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(dialogContext, false),
                child: const Text('Hủy'),
              ),
              FilledButton(
                onPressed: selected == null
                    ? null
                    : () => Navigator.pop(dialogContext, true),
                child: const Text('Duyệt nhận phòng'),
              ),
            ],
          ),
        ),
      );
      if (accepted != true || selected == null) return;
      await widget.api.assignRoom(_bookingId, selected!);
      if (!mounted) return;
      Navigator.pop(context, true);
    } catch (error) {
      if (mounted) _showMessage(_errorMessage(error), error: true);
    } finally {
      if (mounted) setState(() => _assigningRoom = false);
    }
  }

  void _showMessage(String message, {bool error = false}) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        backgroundColor: error ? Colors.red : Colors.green,
      ),
    );
  }
}

class _SourceBadge extends StatelessWidget {
  const _SourceBadge({required this.source});

  final String source;

  @override
  Widget build(BuildContext context) => Chip(
    avatar: const Icon(Icons.link, size: 16),
    label: Text(source),
    visualDensity: VisualDensity.compact,
  );
}

String _sourceLabel(dynamic value) {
  switch ('${value ?? ''}'.trim().toUpperCase()) {
    case 'CHATBOT':
      return 'Chatbot';
    case 'WEB':
      return 'Website';
    case 'RECEPTION':
    case 'RECEPTION_MOBILE':
      return 'Tại quầy';
    case 'MOBILE':
      return 'Ứng dụng';
    case 'LEGACY_API':
      return 'API';
    default:
      return '${value ?? ''}'.trim().isEmpty
          ? 'Không rõ nguồn'
          : '$value'.trim();
  }
}

String _formatDate(dynamic value) {
  if (value == null) return '—';
  final date = value is DateTime ? value : DateTime.tryParse('$value');
  if (date == null) return '$value';
  return '${date.day.toString().padLeft(2, '0')}/'
      '${date.month.toString().padLeft(2, '0')}/'
      '${date.year}';
}

String _money(dynamic value) {
  final amount = num.tryParse('$value') ?? 0;
  final digits = amount.round().toString();
  final buffer = StringBuffer();
  for (var index = 0; index < digits.length; index++) {
    if (index > 0 && (digits.length - index) % 3 == 0) buffer.write('.');
    buffer.write(digits[index]);
  }
  return '${buffer.toString()} đ';
}

String _direction(dynamic value) {
  final direction = '$value'.trim();
  return direction.isEmpty ? '' : ' · Hướng $direction';
}

String _errorMessage(Object error) {
  final message = error.toString().replaceFirst('Bad state: ', '').trim();
  return message.isEmpty ? 'Không thể hoàn tất thao tác.' : message;
}
