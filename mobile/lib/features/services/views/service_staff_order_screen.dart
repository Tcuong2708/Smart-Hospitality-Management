import 'package:flutter/material.dart';
import 'package:may_hotel_app/services/hotel_api_provider.dart';

enum _ServiceGuestMode { walkIn, inHouse }

class ServiceStaffOrderScreen extends StatefulWidget {
  const ServiceStaffOrderScreen({super.key});

  @override
  State<ServiceStaffOrderScreen> createState() =>
      _ServiceStaffOrderScreenState();
}

class _ServiceStaffOrderScreenState extends State<ServiceStaffOrderScreen> {
  final _api = HotelApiProvider();
  final _formKey = GlobalKey<FormState>();
  final _guestName = TextEditingController();
  final _phone = TextEditingController();
  final Map<int, int> _quantities = {};
  List<dynamic> _services = [];
  List<Map<String, dynamic>> _bookings = [];
  _ServiceGuestMode _guestMode = _ServiceGuestMode.walkIn;
  int? _selectedBookingId;
  bool _loading = true;
  bool _submitting = false;
  String? _loadError;

  @override
  void initState() {
    super.initState();
    _loadData();
  }

  @override
  void dispose() {
    _guestName.dispose();
    _phone.dispose();
    super.dispose();
  }

  Future<void> _loadData() async {
    setState(() {
      _loading = true;
      _loadError = null;
    });
    try {
      final services = await _api.getServiceStaffServices();
      final bookings = await _api.getServiceStaffEligibleBookings();
      if (!mounted) return;
      setState(() {
        _services = services;
        _bookings = bookings;
        _selectedBookingId ??= bookings.isEmpty
            ? null
            : int.tryParse('${bookings.first['bookingId'] ?? ''}');
        _loading = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loadError = _errorMessage(error);
        _loading = false;
      });
    }
  }

  String _errorMessage(Object error) {
    final text = error.toString();
    return text.startsWith('Exception: ')
        ? text.substring('Exception: '.length)
        : text;
  }

  String _sourceLabel(dynamic source) {
    return switch ('${source ?? ''}'.trim().toUpperCase()) {
      'CHATBOT' => 'Chatbot',
      'WEB' => 'Website',
      'MOBILE' => 'Ứng dụng',
      'RECEPTION' || 'RECEPTION_MOBILE' => 'Lễ tân',
      'LEGACY_API' => 'Đặt cũ/API',
      _ => 'Khách đang lưu trú',
    };
  }

  String _money(dynamic raw) {
    final value = raw is num
        ? raw.round()
        : (num.tryParse(raw?.toString() ?? '') ?? 0).round();
    final digits = value.toString();
    return digits.replaceAllMapped(
      RegExp(r'\B(?=(\d{3})+(?!\d))'),
      (_) => '.',
    );
  }

  int get _itemCount => _quantities.values.fold<int>(0, (sum, qty) => sum + qty);

  double get _total => _services.fold<double>(0, (sum, service) {
    final id = int.tryParse('${service['id'] ?? ''}') ?? 0;
    final quantity = _quantities[id] ?? 0;
    final price = num.tryParse('${service['price'] ?? ''}')?.toDouble() ?? 0;
    return sum + price * quantity;
  });

  void _changeQuantity(int serviceId, int delta) {
    setState(() {
      final next = (_quantities[serviceId] ?? 0) + delta;
      if (next <= 0) {
        _quantities.remove(serviceId);
      } else {
        _quantities[serviceId] = next;
      }
    });
  }

  Future<void> _submitOrder() async {
    if (!_formKey.currentState!.validate()) return;
    if (_quantities.isEmpty) {
      _showMessage('Chọn ít nhất một dịch vụ.', isError: true);
      return;
    }
    if (_guestMode == _ServiceGuestMode.inHouse &&
        _selectedBookingId == null) {
      _showMessage('Chọn khách đang lưu trú.', isError: true);
      return;
    }

    setState(() => _submitting = true);
    try {
      final receipt = await _api.createServiceStaffOrder(
        bookingId: _guestMode == _ServiceGuestMode.inHouse
            ? _selectedBookingId
            : null,
        guestName: _guestMode == _ServiceGuestMode.walkIn
            ? _guestName.text.trim()
            : null,
        phone: _guestMode == _ServiceGuestMode.walkIn
            ? _phone.text.trim()
            : null,
        items: _quantities.entries
            .map(
              (entry) => <String, dynamic>{
                'serviceId': entry.key,
                'quantity': entry.value,
              },
            )
            .toList(),
      );
      final groupId = receipt['requestGroupId']?.toString();
      if (groupId == null || groupId.isEmpty) {
        throw const HotelApiException(
          'Phiếu đã gửi nhưng máy chủ không trả về mã để in hóa đơn.',
        );
      }
      if (mounted) Navigator.pop(context, groupId);
    } catch (error) {
      if (mounted) _showMessage(_errorMessage(error), isError: true);
    } finally {
      if (mounted) setState(() => _submitting = false);
    }
  }

  void _showMessage(String message, {bool isError = false}) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        backgroundColor: isError ? Colors.red.shade700 : Colors.green.shade700,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Tạo đơn hỗ trợ'),
        actions: [
          IconButton(
            tooltip: 'Tải lại danh sách',
            onPressed: _loading ? null : _loadData,
            icon: const Icon(Icons.refresh_rounded),
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _loadError != null
          ? _loadErrorView()
          : _buildOrderForm(),
      bottomNavigationBar: _loading || _loadError != null || _services.isEmpty
          ? null
          : _buildSubmitBar(),
    );
  }

  Widget _loadErrorView() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.cloud_off_outlined, size: 48),
            const SizedBox(height: 12),
            Text(_loadError!, textAlign: TextAlign.center),
            const SizedBox(height: 12),
            OutlinedButton.icon(
              onPressed: _loadData,
              icon: const Icon(Icons.refresh),
              label: const Text('Thử lại'),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildOrderForm() {
    return Form(
      key: _formKey,
      child: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SegmentedButton<_ServiceGuestMode>(
                  segments: const [
                    ButtonSegment(
                      value: _ServiceGuestMode.walkIn,
                      icon: Icon(Icons.person_add_alt_1),
                      label: Text('Khách vãng lai'),
                    ),
                    ButtonSegment(
                      value: _ServiceGuestMode.inHouse,
                      icon: Icon(Icons.hotel),
                      label: Text('Khách lưu trú'),
                    ),
                  ],
                  selected: {_guestMode},
                  onSelectionChanged: (selection) =>
                      setState(() => _guestMode = selection.first),
                ),
                const SizedBox(height: 12),
                if (_guestMode == _ServiceGuestMode.walkIn) ...[
                  TextFormField(
                    controller: _guestName,
                    textCapitalization: TextCapitalization.words,
                    decoration: const InputDecoration(
                      labelText: 'Tên khách *',
                      prefixIcon: Icon(Icons.person_outline),
                      border: OutlineInputBorder(),
                    ),
                    validator: (value) {
                      if ((value ?? '').trim().length < 2) {
                        return 'Nhập tên khách.';
                      }
                      return null;
                    },
                  ),
                  const SizedBox(height: 8),
                  TextFormField(
                    controller: _phone,
                    keyboardType: TextInputType.phone,
                    decoration: const InputDecoration(
                      labelText: 'Số điện thoại (không bắt buộc)',
                      prefixIcon: Icon(Icons.phone_outlined),
                      border: OutlineInputBorder(),
                    ),
                    validator: (value) {
                      final phone = (value ?? '').replaceAll(
                        RegExp(r'[\s()-]'),
                        '',
                      );
                      if (phone.isNotEmpty &&
                          !RegExp(r'^\+?[0-9]{9,15}$').hasMatch(phone)) {
                        return 'Số điện thoại phải có từ 9 đến 15 chữ số.';
                      }
                      return null;
                    },
                  ),
                ] else if (_bookings.isEmpty)
                  const Text(
                    'Hiện không có khách đang lưu trú. Hãy chọn khách vãng lai để tạo đơn.',
                    style: TextStyle(color: Colors.blueGrey),
                  )
                else
                  DropdownButtonFormField<int>(
                    key: ValueKey(_selectedBookingId),
                    initialValue: _selectedBookingId,
                    isExpanded: true,
                    decoration: const InputDecoration(
                      labelText: 'Chọn khách / phòng',
                      prefixIcon: Icon(Icons.meeting_room_outlined),
                      border: OutlineInputBorder(),
                    ),
                    items: _bookings
                        .map((booking) {
                          final id = int.tryParse(
                            '${booking['bookingId'] ?? ''}',
                          );
                          final room = '${booking['roomName'] ?? ''}'.trim();
                          final name = '${booking['guestName'] ?? 'Khách'}';
                          final source = _sourceLabel(booking['bookingSource']);
                          return DropdownMenuItem<int>(
                            value: id,
                            child: Text(
                              '${room.isEmpty ? 'Đơn #$id' : room} · $name · $source',
                              overflow: TextOverflow.ellipsis,
                            ),
                          );
                        })
                        .where((item) => item.value != null)
                        .toList(),
                    onChanged: (value) =>
                        setState(() => _selectedBookingId = value),
                    validator: (value) => value == null
                        ? 'Chọn khách đang lưu trú.'
                        : null,
                  ),
                const SizedBox(height: 10),
                const Text(
                  'Dịch vụ',
                  style: TextStyle(fontSize: 17, fontWeight: FontWeight.bold),
                ),
              ],
            ),
          ),
          Expanded(
            child: _services.isEmpty
                ? const Center(child: Text('Chưa có dịch vụ khả dụng.'))
                : ListView.separated(
                    padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
                    itemCount: _services.length,
                    separatorBuilder: (_, _) => const SizedBox(height: 8),
                    itemBuilder: (context, index) {
                      final service = _services[index];
                      final id = int.tryParse('${service['id'] ?? ''}') ?? 0;
                      final quantity = _quantities[id] ?? 0;
                      return Card(
                        child: ListTile(
                          title: Text(
                            '${service['name'] ?? 'Dịch vụ'}',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                          subtitle: Text(
                            '${_money(service['price'])} đ',
                            style: TextStyle(
                              color: Theme.of(context).colorScheme.primary,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                          trailing: SizedBox(
                            width: 132,
                            child: Row(
                              mainAxisAlignment: MainAxisAlignment.end,
                              children: [
                                IconButton(
                                  visualDensity: VisualDensity.compact,
                                  onPressed: quantity == 0
                                      ? null
                                      : () => _changeQuantity(id, -1),
                                  icon: const Icon(Icons.remove_circle_outline),
                                ),
                                SizedBox(
                                  width: 24,
                                  child: Text(
                                    '$quantity',
                                    textAlign: TextAlign.center,
                                    style: const TextStyle(
                                      fontWeight: FontWeight.bold,
                                    ),
                                  ),
                                ),
                                IconButton(
                                  visualDensity: VisualDensity.compact,
                                  onPressed: id <= 0
                                      ? null
                                      : () => _changeQuantity(id, 1),
                                  icon: const Icon(Icons.add_circle_outline),
                                ),
                              ],
                            ),
                          ),
                        ),
                      );
                    },
                  ),
          ),
        ],
      ),
    );
  }

  Widget _buildSubmitBar() {
    return SafeArea(
      top: false,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 10, 16, 12),
        child: Row(
          children: [
            Expanded(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('$_itemCount sản phẩm'),
                  Text(
                    '${_money(_total)} đ',
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                ],
              ),
            ),
            FilledButton.icon(
              onPressed: _submitting || _itemCount == 0 ? null : _submitOrder,
              icon: _submitting
                  ? const SizedBox.square(
                      dimension: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.receipt_long),
              label: const Text('Tạo đơn & in'),
            ),
          ],
        ),
      ),
    );
  }
}
