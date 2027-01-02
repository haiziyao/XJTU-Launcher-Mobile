package cn.xjtu.launcher.feature.campus

internal data class ServiceGroup(val title: String, val hint: String, val kinds: List<String>)

// The first operation is a read-only entry point. Details and actions follow their parent query.
// Dedicated academic pages, campus notices and library seats have their own navigation.
internal val serviceGroups: List<ServiceGroup> = listOf(
    ServiceGroup(
        "课程与作业", "按课程查作业、资料和提交记录",
        listOf(
            "courses", "courseWork", "activities", "activity", "attachment", "replay",
            "submissions", "saveWork", "submitWork"
        )
    ),
    ServiceGroup(
        "学习资源", "查找网盘文件和教材，查看已用空间",
        listOf("drive", "textbooks", "driveUsage", "storage")
    ),
    ServiceGroup(
        "校园卡账单与餐券", "查余额、历史消费和加餐券",
        listOf("balance", "transactions", "coupons")
    ),
    ServiceGroup(
        "校车班次与预约", "按日期和方向查车",
        listOf("busLines", "busBookings")
    ),
    ServiceGroup(
        "校园通讯录", "找老师、查院系和部门电话",
        listOf("teachers", "departments")
    ),
    ServiceGroup(
        "场馆预约", "可约场地与时段",
        listOf(
            "venueProjects", "venueAvailability", "venueOrders", "facilities", "venueRestrictions",
            "scanPermission", "bookVenue", "cancelVenue", "orderDetails", "sportsOrder"
        )
    ),
    ServiceGroup(
        "体测", "场次、成绩与免测",
        listOf(
            "fitnessPlans", "fitnessNotices", "fitnessTips", "fitnessDates", "fitnessSlots",
            "fitnessClass", "fitnessBooking", "bookFitness", "cancelFitness",
            "fitnessYears", "fitnessReport", "fitnessItem", "vision", "exemptionYears", "fitnessExemption"
        )
    ),
    ServiceGroup(
        "校园跑", "成绩、记录与免跑",
        listOf("runningTerms", "runningScore", "runningRecords", "runningRules", "runningExemption")
    ),
    ServiceGroup(
        "体育课", "课程信息与作业",
        listOf("sportsStudent", "sportsGrades", "sportsWork")
    ),
    ServiceGroup(
        "赛事报名", "赛事详情与报名",
        listOf("sportsEvents", "myEvents", "event", "registerEvent", "withdrawEvent")
    ),
    ServiceGroup(
        "日程与待办", "待办与逾期提醒",
        listOf("tasks", "agenda", "taskCounts", "overdue")
    ),
    ServiceGroup(
        "我的消息", "未读数与收件箱",
        listOf("messages", "unread", "history", "openMessage")
    ),
    ServiceGroup(
        "办事大厅", "服务分类与预约记录",
        listOf("categories", "myServices", "reservations")
    ),
    ServiceGroup(
        "请假与销假", "条件与请假申请",
        listOf("leavePreview", "leaveHistory", "leaveWindow", "uploadLeave", "applyLeave", "withdrawLeave", "cancelLeave")
    )
)
