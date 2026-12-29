# 车辆只读状态

## 读数从哪里来

`VehicleSession` 持有一个 `AndroidVehicleReader` 连接，供前台界面和 `vehicle_basic` 复用。
界面启动后每轮读取完成约一秒后重新采样，停止时清空快照。工具每次查询独立读取，同次查询内复用原始字段。
`VehicleStatusReader` 统一校验并换算。失败保留缺失原因，零值需要和其他读数一样通过校验。

标准属性来自 `assets/vehicle/vehicle_properties.json`。普通车机有可申请的危险权限时，首页提供授权入口。
系统未提供的权限和签名权限不会进入申请列表。车机设备电池与历史读数均不能代替车辆信号。

五菱星光 Android 13 实测标准服务的厂牌和车型为 `Toy Vehicle` 和 `Speedy Model`。
即使属性状态是 AVAILABLE，返回的满电、满油、零里程或 P 挡也可能是参考实现的初始值。
识别任一演示标识即禁用整套标准数据。`BundledVehicleReader` 还需匹配 `assets/vehicle/profiles/sgmw-f511c.json` 中的里程和挡位常量才会选用五菱规则。
`AndroidVehicleReader.readBundled` 逐条核对本机 `VehiclePropertyIds` 的名称与编号，
再通过应用自身的 `CarPropertyManager` 读取。权限被拒或信号无效时保留缺失，不回退到演示数据。

## 各字段的含义

| 工具字段 | 标准车机 | 已适配的五菱信号 |
|---|---|---|
| BATTERY_PERCENT | EV_BATTERY_LEVEL 默认按 Wh 除以有效容量，优先 EV_CURRENT_BATTERY_CAPACITY，其次 INFO_EV_BATTERY_CAPACITY。明确配置 percent 时直接校验百分比 | POWER_BATTERY_SOC，属性不支持时尝试 BATTERY_SOC |
| FUEL_LITERS / FUEL_PERCENT | FUEL_LEVEL 毫升换升，百分比需要 INFO_FUEL_CAPACITY | 暂无已核实的剩余油量字段 |
| PERF_ODOMETER | 总里程，km | VEHICLE_ODOMETER 及有效位 |
| RANGE_KM | RANGE_REMAINING 米换公里 | 无已核实的综合续航 |
| EV_RANGE_KM / FUEL_RANGE_KM | 车型未提供时不可用 | EV_REMAINING_ODOMETER / FUEL_VEHICLE_REMAINING_ODOMETER，分别报告，不相加或反推电量、油量 |
| SPEED_KMH | PERF_VEHICLE_SPEED 的绝对值乘 3.6，连续信号超过 5 秒视为失效 | DISPLAYED_VEHICLE_SPEED，仪表零速时核验 VEHICLE_SPEED_AVERAGE_DRIVEN_ABS 和有效位 |
| GEAR_SELECTION / PARKING_BRAKE_ON | VehicleGear / 驻车制动开关 | VEHICLE_ACTUAL_GEAR_STATUS 及有效位、ELECTRIC_PARK_BRAKE_STATUS，按厂商枚举转换 |

五菱有效位为 0 表示有效。挡位 10 为 P、11 为运动挡、12 为 D、13 为 N、14 为 R。
电子驻车制动 1 为释放，2 为锁止。切换中或未知值不可用于确认驻车。

## 本机适配（v1.7.0）

1. `AndroidVehicleReader.discover` 枚举应用可见的属性配置。目录跟随连接复用，进入前台、权限变化或手动刷新后重建。`VehicleDiscovery` 检查全局区域、只读访问、数值类型、变化模式、公开常量名称和单位。仅有数字编号、同号多义和存在未解析有效位的属性不作候选。内置配置使用过的信号从候选中排除。
2. `AdaptiveVehicleReader` 在前台每 15 秒轮流比对一个候选，参考路径固定为标准或内置读取器。比较结果只保留在当前会话，不计入仪表核验。模型通过 `vehicle_discover`、`vehicle_inspect`、`vehicle_sample`、`vehicle_validate`、`vehicle_diagnose` 查询。读取样本需要本车目录中的字段与编号同时匹配。模型拿不到配置写入工具或车机指纹。
3. 车主在工程师模式录入参考数值，可主动选择通过已授权的无障碍服务从同屏系统车机窗口提取明确标注字段和单位的唯一建议值。`InstrumentReference` 不截图、不上传界面、不自动提交。车况工具的读数仍可能随模型请求发出。
4. 仅在应用前台、驻车可确认、系统未限制且无 Skydive 任务时允许修改。采样后再查运动状态和目录版本。百分比和距离允许 0.5 单位误差，前后至少变化 1 单位。油量允许 0.1 L 误差，至少变化 0.2 L。要求变化量一致，总里程不能倒退。核验冲突会清除该候选的进度和映射。
5. 两点通过后由车主逐字段启用，支持回退一版。`VehicleProfiles` 在应用私有无备份目录原子保存，只允许七个展示字段。核验点由 Android Keystore 加密，密钥不可用时进度仅在内存保存。软件版本与可见属性配置的摘要变化后旧记录失效。车速、挡位和驻车制动始终由标准或签名内置规则处理。

## 驾驶状态与操作限制

`MOTION_STATE` 的判断顺序如下。

1. 无有效车速时状态未知。非零车速包括倒车、蠕行，按行驶处理。
2. 零速并且 P 挡，或零速且 N 挡并已锁止驻车制动时判为驻车。
3. 其他零速状态只确认静止。例如 D 挡等红灯不能触发停车后自动打开网址。

系统驾驶限制和车辆运动状态分别判断。系统受限或检测到移动时收起交互入口。
排队的网址仅在已确认驻车且界面不受限时自动打开。预览开关只影响限制，不伪造运动状态。

## 验证记录与待验证项

v1.7.0 为离车开发。尚未确认各厂商车机公开常量和窗口的实际覆盖率，需在实车复核内置配置匹配、首轮发现、权限变化、两次驻车核验及回退。

2026-12-29 使用签名 release 在五菱星光真车驻车时核对了首页与只读信号。
电量、两路续航、总里程、零速、P 挡驻车一致。未记录车主数据、设备地址或原始日志。
非零车速单位、实际行驶与临停切换、车机服务重连还需真车交叉验证。新增燃油量信号前需核实来源、量纲及有效位。
