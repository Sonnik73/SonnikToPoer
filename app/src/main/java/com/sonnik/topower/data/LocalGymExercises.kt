package com.sonnik.topower.data

import com.sonnik.topower.data.EquipmentType.*
import com.sonnik.topower.domain.Muscle.*

private val localGym = listOf(
    GymExercise(
        KETTLEBELL, "Гоблет-присед с гирей", "Kettlebell goblet squat", setOf(QUADS, GLUTES, ADDUCTORS), 8..12,
        "• Держите гирю за дужку у груди, локти направьте вниз.\n• Присядьте, сохраняя опору на всю стопу и ведя колени по линии носков.\n• Поднимитесь, удерживая гирю близко к телу.",
        "• Hold the bell by the horns at your chest with elbows down.\n• Squat with feet planted and knees tracking over toes.\n• Stand up keeping the bell close to your body.",
        "Кубковый присед с гирей", "Приседания с гирей",
    ),
    GymExercise(
        KETTLEBELL, "Махи гирей двумя руками", "Two-handed kettlebell swing", setOf(GLUTES, HAMSTRINGS, LOWER_BACK), 10..15,
        "• Поставьте гирю перед собой, отведите таз назад и возьмитесь за дужку обеими руками.\n• Заведите гирю между бёдер и разогните тазобедренные суставы, давая гире подняться до уровня груди.\n• На обратном ходе отведите таз назад. После последнего маха подконтрольно поставьте гирю на пол.",
        "• Place the bell in front of you, hinge at the hips and grip the handle with both hands.\n• Hike it between your thighs and drive your hips forward to float the bell to chest height.\n• Hinge again as it returns. Park the bell under control after the last swing.",
        "Русский мах гирей", "Свинг с гирей", "Kettlebell swing",
    ),
    GymExercise(
        KETTLEBELL, "Становая тяга с гирей", "Kettlebell deadlift", setOf(GLUTES, HAMSTRINGS, QUADS, LOWER_BACK), 8..12,
        "• Поставьте гирю между стопами и возьмитесь за дужку двумя руками.\n• Напрягите корпус и встаньте, одновременно разгибая колени и бёдра.\n• Отведите таз назад и плавно поставьте гирю на пол.",
        "• Place the bell between your feet and grip it with both hands.\n• Brace and stand up by extending your knees and hips together.\n• Hinge back and set the bell down gently.",
        "Становая с гирей", "Тяга гири с пола",
    ),
    GymExercise(
        KETTLEBELL, "Жим гири одной рукой стоя", "Single-arm kettlebell press", setOf(FRONT_DELTS, SIDE_DELTS, TRICEPS), 6..10,
        "• Поддерживая гирю второй рукой, подведите её к плечу. Держите кисть прямо.\n• Выжмите гирю вверх без толчка ногами и наклона в сторону.\n• Верните к плечу и повторите другой рукой. Если вес велик, используйте более лёгкий снаряд.",
        "• Use both hands to bring the bell to one shoulder and keep the wrist straight.\n• Press overhead without leg drive or side bending.\n• Lower to your shoulder and switch sides. Choose a lighter weight if needed.",
        "Жим гири стоя", "Жим гири над головой",
    ),
    GymExercise(
        KETTLEBELL, "Тяга гири одной рукой в наклоне", "One-arm kettlebell row", setOf(LATS, TRAPS, BICEPS, REAR_DELTS), 8..12,
        "• Сделайте небольшой шаг вперёд и обопритесь свободной рукой о бедро.\n• Наклонитесь с ровной спиной и потяните гирю к поясу, ведя локоть назад.\n• Опустите гирю без поворота корпуса и смените руку.",
        "• Stagger your stance and brace your free hand against your thigh.\n• Hinge with a neutral spine and drive your elbow back to row the bell to your waist.\n• Lower without twisting and switch arms.",
        "Тяга гири к поясу", "Kettlebell bent over row",
    ),
    GymExercise(
        KETTLEBELL, "Выпады назад с гирей", "Kettlebell reverse lunge", setOf(GLUTES, QUADS, ADDUCTORS), 8..12,
        "• Держите гирю двумя руками у груди, поставьте стопы на ширине таза.\n• Шагните назад и опустите заднее колено до комфортной глубины.\n• Оттолкнитесь всей передней стопой, вернитесь в стойку и смените ногу.",
        "• Hold the bell at chest height with both hands and stand with feet hip-width apart.\n• Step back and lower your rear knee to a comfortable depth.\n• Push through the front foot to stand and switch legs.",
        "Обратные выпады с гирей",
    ),
    GymExercise(
        SANDBAG, "Приседания с мешком у груди", "Sandbag bear hug squat", setOf(QUADS, GLUTES, ADDUCTORS, ABS), 8..15,
        "• Обхватите мешок обеими руками и прижмите к груди.\n• Присядьте, удерживая пятки на полу и колени на линии носков.\n• Встаньте, не отрывая мешок от корпуса.",
        "• Hug the bag firmly against your chest.\n• Squat with heels planted and knees tracking over your toes.\n• Stand while keeping the bag close.",
        "Присед с сэндбэгом", "Приседания с мешком",
    ),
    GymExercise(
        SANDBAG, "Становая тяга с мешком", "Sandbag deadlift", setOf(GLUTES, QUADS, HAMSTRINGS, LOWER_BACK), 8..12,
        "• Поставьте мешок между стопами и возьмитесь за две симметричные ручки.\n• Напрягите корпус и выпрямите ноги и бёдра, поднимая мешок близко к себе.\n• Отведите таз назад и поставьте мешок на пол, сгибая колени.",
        "• Place the bag between your feet and take two matching handles.\n• Brace and extend your legs and hips with the bag close to you.\n• Hinge and bend your knees to return it to the floor.",
        "Становая с сумкой", "Тяга мешка с пола",
    ),
    GymExercise(
        SANDBAG, "Тяга мешка к поясу в наклоне", "Bent-over sandbag row", setOf(LATS, BICEPS, TRAPS, REAR_DELTS), 8..15,
        "• Возьмите мешок за боковые ручки, слегка согните колени и отведите таз назад.\n• Наклонитесь и подтяните мешок к животу, ведя локти назад.\n• Медленно выпрямите руки, сохраняя наклон корпуса.",
        "• Use the side handles, soften your knees and hinge back.\n• Row the bag toward your abdomen with elbows moving back.\n• Straighten your arms slowly and hold the torso angle.",
        "Тяга сэндбэга в наклоне", "Тяга мешка в наклоне",
    ),
    GymExercise(
        SANDBAG, "Выпады назад с мешком", "Sandbag reverse lunge", setOf(GLUTES, QUADS, ADDUCTORS), 8..12,
        "• Прижмите мешок к груди обеими руками и встаньте устойчиво.\n• Шагните назад и согните обе ноги, сохраняя переднюю стопу на полу.\n• Вернитесь в стойку за счёт передней ноги и повторите на другую сторону.",
        "• Hug the bag to your chest and find a stable stance.\n• Step back and bend both knees with your front foot planted.\n• Drive through the front leg to stand and repeat on the other side.",
        "Выпады с сэндбэгом",
    ),
    GymExercise(
        SANDBAG, "Румынская тяга с мешком", "Sandbag Romanian deadlift", setOf(HAMSTRINGS, GLUTES, LOWER_BACK), 8..12,
        "• Держите мешок за ручки у бёдер и слегка согните колени.\n• Отведите таз назад, опуская мешок вдоль ног до натяжения мышц задней поверхности бедра.\n• Разогните бёдра без переразгибания поясницы.",
        "• Hold the handles at thigh height with knees slightly bent.\n• Push your hips back and lower the bag close to your legs until your hamstrings stretch.\n• Extend your hips without arching the lower back.",
        "Румынская тяга с сэндбэгом", "Sandbag RDL",
    ),
    GymExercise(
        SANDBAG, "Ягодичный мост с мешком", "Sandbag glute bridge", setOf(GLUTES, HAMSTRINGS), 10..15,
        "• Лягте на спину, согните ноги и придерживайте мешок на сгибе бёдер.\n• Упритесь стопами и поднимите таз до прямой линии от плеч до коленей.\n• Сделайте паузу и медленно опуститесь, удерживая мешок руками.",
        "• Lie on your back with knees bent and steady the bag across your hip crease.\n• Press through your feet to bring hips in line with shoulders and knees.\n• Pause and lower slowly while holding the bag in place.",
        "Мостик с мешком",
    ),
    GymExercise(
        PLATE, "Подъём блина перед собой", "Plate front raise", setOf(FRONT_DELTS), 10..15,
        "• Выберите лёгкий диск, который можно надёжно удержать двумя руками за края или вырезы.\n• Поднимите его перед собой до уровня плеч, слегка согнув локти.\n• Опустите диск медленно, без раскачки.",
        "• Choose a light plate you can grip securely with both hands at the rim or handles.\n• With elbows slightly bent, raise it in front to shoulder height.\n• Lower slowly without swinging.",
        "Подъём диска перед собой", "Махи блином",
    ),
    GymExercise(
        PLATE, "Скручивания с блином на груди", "Weight plate crunch", setOf(ABS), 12..20,
        "• Лягте на спину, согните ноги и удерживайте блин обеими руками у груди.\n• На выдохе приблизьте рёбра к тазу и слегка приподнимите лопатки.\n• Плавно вернитесь, сохраняя шею расслабленной.",
        "• Lie with knees bent and hold the plate firmly against your chest.\n• Exhale, bringing ribs toward pelvis to lift the shoulder blades slightly.\n• Lower slowly and keep your neck relaxed.",
        "Скручивания с диском", "Пресс с блином",
    ),
    GymExercise(
        BARBELL, "Жим штанги лёжа узким хватом", "Close-grip barbell bench press", setOf(TRICEPS, CHEST, FRONT_DELTS), 6..10,
        "• Настройте страховочные упоры или попросите подстраховать. Возьмитесь за гриф на ширине плеч.\n• Плавно опустите гриф к нижней части груди, сохраняя кисти над локтями.\n• Выжмите штангу вверх, удерживая стопы и лопатки на месте.",
        "• Set safeties or use a spotter. Take a shoulder-width grip.\n• Lower the bar toward the lower chest with wrists stacked over elbows.\n• Press up with feet and shoulder blades planted.",
        "Жим узким хватом", "Жим штанги на трицепс",
        support = BENCH,
    ),
    GymExercise(
        BARBELL, "Ягодичный мост со штангой на скамье", "Barbell hip thrust", setOf(GLUTES, HAMSTRINGS), 8..12,
        "• Зафиксируйте скамью горизонтально. Обопритесь лопатками, расположите гриф с мягкой накладкой на сгибе бёдер.\n• Удерживайте гриф и поднимите таз до линии плеч и коленей.\n• Плавно опустите таз, сохраняя опору всей стопой.",
        "• Secure the bench flat. Rest your shoulder blades on it with the padded bar across your hip crease.\n• Steady the bar and lift your hips in line with shoulders and knees.\n• Lower slowly with your whole foot planted.",
        "Хип траст со штангой", "Ягодичный мост со штангой",
        support = BENCH,
    ),
    GymExercise(
        CABLE, "Тяга верхнего блока с канатом", "Rope lat pulldown", setOf(LATS, TERES_MAJOR, BICEPS), 8..12,
        "• Закрепите канат на верхнем блоке и сядьте, зафиксировав бёдра под валиком.\n• Возьмитесь над упорами и потяните концы каната к плечам, ведя локти вниз.\n• Плавно выпрямите руки без раскачки.",
        "• Attach the rope to the high pulley and secure your thighs under the pad.\n• Grip above the stops and draw the ends toward your shoulders, driving elbows down.\n• Extend your arms slowly without swinging.",
        "Тяга каната сверху", "Вертикальная тяга с канатом",
        handles = setOf(ROPE),
    ),
    GymExercise(
        CABLE, "Разгибание рук на блоке с прямой рукоятью", "Straight bar triceps pushdown", setOf(TRICEPS), 10..15,
        "• Закрепите прямую перекладину на верхнем блоке, возьмитесь хватом сверху.\n• Прижмите локти к бокам и разогните руки до бёдер.\n• Подконтрольно согните локти, сохраняя плечи неподвижными.",
        "• Attach a straight bar to the high pulley and use an overhand grip.\n• Keep elbows close and extend the arms toward your thighs.\n• Bend your elbows under control with upper arms still.",
        "Жим вниз с прямым грифом", "Трицепс с прямой перекладиной",
        handles = setOf(STRAIGHT_HANDLE),
    ),
    GymExercise(
        CABLE, "Разгибание рук на блоке с изогнутой рукоятью", "Angled bar triceps pushdown", setOf(TRICEPS), 10..15,
        "• Пристегните изогнутую рукоять к верхнему блоку и возьмитесь за симметричные участки изгиба.\n• Удерживайте запястья ровно, локти у корпуса и выпрямите руки вниз.\n• Верните рукоять медленно, без движения плечами.",
        "• Clip the angled bar to the high pulley and grip matching sections of the bends.\n• With neutral wrists and elbows close, extend your arms down.\n• Return slowly with your upper arms still.",
        "Разгибание рук с кривым грифом на блоке", "Трицепс с изогнутым грифом", "EZ bar pushdown",
        handles = setOf(CURVED_HANDLE),
    ),
    GymExercise(
        CABLE, "Тяга верхнего блока обратным хватом", "Underhand lat pulldown", setOf(LATS, BICEPS, TERES_MAJOR), 8..12,
        "• Закрепите перекладину и возьмитесь за неё ладонями к себе примерно на ширине плеч. Зафиксируйте бёдра.\n• Потяните рукоять к верху груди, опуская локти к бокам.\n• Выпрямите руки медленно, не отклоняясь далеко назад.",
        "• Attach the bar, take a shoulder-width underhand grip and secure your thighs.\n• Pull toward the upper chest with elbows moving down by your sides.\n• Return slowly without leaning far back.",
        "Вертикальная тяга обратным хватом", "Reverse grip pulldown",
        handles = setOf(STRAIGHT_HANDLE, CURVED_HANDLE),
    ),
    GymExercise(
        CABLE, "Пуловер с канатом на верхнем блоке", "Straight-arm rope pulldown", setOf(LATS, TERES_MAJOR), 10..15,
        "• Возьмите концы каната над упорами и отступите от верхнего блока. Слегка наклонитесь.\n• Ведите руки по дуге к бёдрам, сохраняя небольшой сгиб в локтях.\n• Плавно вернитесь, удерживая спину ровной.",
        "• Grip the rope above the stops, step away from the high pulley and hinge slightly.\n• Sweep your arms toward your thighs with a slight fixed elbow bend.\n• Return under control with a neutral spine.",
        "Тяга каната прямыми руками", "Rope pullover",
        handles = setOf(ROPE),
    ),
    GymExercise(
        PULL_UP_BAR, "Подтягивания прямым хватом на ширине плеч", "Shoulder-width pull-up", setOf(LATS, BICEPS, BRACHIALIS, TERES_MAJOR), 5..10,
        "• Возьмитесь за турник сверху на ширине плеч и слегка опустите лопатки.\n• Подтянитесь, направляя локти к бокам и сохраняя корпус устойчивым.\n• Медленно опуститесь до комфортного выпрямления рук.",
        "• Take a shoulder-width overhand grip and gently depress your shoulder blades.\n• Pull your elbows toward your sides and keep your torso steady.\n• Lower slowly to a comfortable arm extension.",
        "Классические подтягивания", "Подтягивания средним хватом",
    ),
    GymExercise(
        PULL_UP_BAR, "Подтягивания обратным хватом на ширине плеч", "Shoulder-width chin-up", setOf(LATS, BICEPS, BRACHIALIS), 5..10,
        "• Возьмитесь за турник ладонями к себе на ширине плеч.\n• Подтянитесь без рывка, ведя локти вниз и сохраняя шею в нейтральном положении.\n• Опуститесь плавно без раскачки.",
        "• Grip the bar shoulder-width apart with palms facing you.\n• Pull up smoothly with elbows moving down and neck neutral.\n• Lower slowly without swinging.",
        "Подтягивания средним обратным хватом", "Chin up",
    ),
    GymExercise(
        DIP_BARS, "Отжимания на брусьях", "Parallel bar dip", setOf(CHEST, TRICEPS, FRONT_DELTS), 6..12,
        "• Выйдите в устойчивый упор на брусьях, слегка наклоните корпус вперёд.\n• Согните локти и опуститесь до комфортной для плеч глубины.\n• Выжмите себя вверх без раскачки и пожимания плечами.",
        "• Support yourself on the bars and lean forward slightly.\n• Bend your elbows and lower only as far as your shoulders comfortably allow.\n• Press up without swinging or shrugging.",
        "Брусья на грудь", "Chest dips", "Dips",
    ),
    GymExercise(
        DIP_BARS, "Отжимания на брусьях с акцентом на трицепс", "Triceps dip on parallel bars", setOf(TRICEPS, CHEST, FRONT_DELTS), 6..12,
        "• Выйдите в упор и держите корпус близко к вертикали.\n• Плавно согните руки, направляя локти назад, до комфортной глубины.\n• Разогните локти и стабилизируйте плечи наверху.",
        "• Support yourself on the bars with your torso nearly upright.\n• Bend your elbows back and lower to a comfortable depth.\n• Extend your elbows and steady the shoulders at the top.",
        "Брусья на трицепс", "Вертикальные отжимания на брусьях",
    ),
    GymExercise(
        AB_STATION, "Подъём коленей в упоре на брусьях", "Captain’s chair knee raise", setOf(ABS), 10..15,
        "• Обопритесь на опоры стойки, прижмите спину к подушке и стабилизируйте плечи.\n• Поднимите согнутые колени к груди, слегка подкручивая таз.\n• Опускайте колени медленно, не отрывая спину и не раскачиваясь.",
        "• Support yourself on the station with your back against the pad and shoulders stable.\n• Raise bent knees toward your chest, curling your pelvis slightly.\n• Lower slowly with back supported and no swinging.",
        "Подъём коленей в локтевом упоре", "Пресс на брусьях", "Vertical knee raise",
    ),
    GymExercise(
        AB_STATION, "Подъём ног в упоре на брусьях", "Captain’s chair leg raise", setOf(ABS, QUADS), 8..12,
        "• Займите устойчивый упор, прижмите спину к подушке и слегка согните колени.\n• Плавно поднимите ноги перед собой, сохраняя контроль над поясницей.\n• Медленно опустите ноги. Если спина отрывается от опоры, сильнее согните колени.",
        "• Brace against the back pad and keep a slight bend in the knees.\n• Lift your legs forward while controlling your lower back.\n• Lower slowly. Bend your knees further if your back comes off the pad.",
        "Подъём прямых ног на брусьях", "Подъём ног в локтевом упоре", "Vertical leg raise",
    ),
    GymExercise(
        AB_STATION, "Косые подъёмы коленей в упоре", "Captain’s chair oblique knee raise", setOf(OBLIQUES, ABS), 8..12,
        "• Прижмите спину к подушке стойки и зафиксируйте плечи.\n• Подведите согнутые колени к одному боку, слегка подкручивая таз.\n• Плавно опустите ноги и повторите в другую сторону без раскачки.",
        "• Rest your back against the pad and stabilize your shoulders.\n• Bring bent knees toward one side, gently curling your pelvis.\n• Lower and alternate sides without swinging.",
        "Косые скручивания на брусьях", "Боковой подъём коленей в упоре",
    ),
    GymExercise(
        DUMBBELL, "Жим гантелей на наклонной скамье", "Incline dumbbell bench press", setOf(CHEST, FRONT_DELTS, TRICEPS), 8..12,
        "• Зафиксируйте спинку под углом 15–30 градусов, упритесь стопами и сведите лопатки.\n• Выжмите гантели от верхней части груди, сохраняя кисти над локтями.\n• Плавно опустите до удобной глубины, удерживая плечи на опоре.",
        "• Lock the backrest at 15–30 degrees, plant your feet and retract your shoulder blades.\n• Press the dumbbells from your upper chest with wrists over elbows.\n• Lower to a comfortable depth with your shoulders supported.",
        "Наклонный жим гантелей", "Жим гантелей под углом",
        support = BENCH,
    ),
    GymExercise(
        DUMBBELL, "Сгибание рук с гантелями на наклонной скамье", "Incline dumbbell curl", setOf(BICEPS, BRACHIALIS), 8..12,
        "• Закрепите спинку под углом 45–60 градусов. Сядьте, опустив руки по бокам.\n• Поднимите гантели к плечам ладонями вверх, не выводя локти вперёд.\n• Медленно разогните руки до комфортного натяжения.",
        "• Lock the backrest at 45–60 degrees. Sit with arms hanging by your sides.\n• Curl the weights with palms up and elbows kept in place.\n• Lower slowly to a comfortable stretch.",
        "Бицепс на наклонной скамье", "Подъём гантелей на бицепс под углом",
        support = BENCH,
    ),
    GymExercise(
        DUMBBELL, "Тяга гантелей с упором грудью в скамью", "Chest-supported incline dumbbell row", setOf(LATS, TRAPS, REAR_DELTS, BICEPS), 8..12,
        "• Закрепите скамью под углом 30–45 градусов. Лягте грудью на спинку и упритесь стопами в пол.\n• Потяните гантели к нижним рёбрам, ведя локти назад.\n• Медленно опустите руки, сохраняя контакт груди со скамьёй.",
        "• Lock the bench at 30–45 degrees. Lie chest down on the pad and plant your feet.\n• Row the dumbbells toward the lower ribs, drawing elbows back.\n• Lower slowly with your chest against the pad.",
        "Тяга гантелей на наклонной скамье", "Incline dumbbell row",
        support = BENCH,
    ),
    GymExercise(
        DUMBBELL, "Разведение гантелей лёжа на животе на скамье", "Incline bench reverse fly", setOf(REAR_DELTS, TRAPS), 12..20,
        "• Зафиксируйте скамью под небольшим наклоном, лягте грудью на спинку и возьмите лёгкие гантели.\n• Разведите руки в стороны, сохраняя небольшой сгиб в локтях.\n• Подконтрольно опустите гантели без рывка плечами.",
        "• Lock the bench at a low incline and lie chest down holding light dumbbells.\n• Raise your arms out to the sides with a slight bend in the elbows.\n• Lower under control without shrugging.",
        "Задняя дельта на наклонной скамье", "Разводка гантелей лёжа на животе",
        support = BENCH,
    ),
)

val EXERCISE_PACK_6 = localGym.map { it.exercise }
internal val LOCAL_GYM_TECHNIQUE = localGym.associate { it.exercise.nameRu to it.technique }

private val preacherBench = listOf(
    GymExercise(
        DUMBBELL, "Молотки на скамье Скотта", "Preacher hammer curl", setOf(BRACHIALIS, BRACHIORADIALIS, BICEPS), 10..12,
        "• Отрегулируйте сиденье. Прижмите заднюю поверхность плеча к подушке и держите гантель большим пальцем вверх.\n• Согните руку, сохраняя нейтральный хват и не отрывая плечо от подушки.\n• Медленно опустите гантель без рывка в локте. Выполните столько же повторов другой рукой.",
        "• Adjust the seat. Rest the back of your upper arm on the pad and hold a dumbbell with your thumb up.\n• Curl the weight with a neutral grip, keeping your upper arm on the pad.\n• Lower slowly without snapping the elbow straight. Repeat on the other side.",
        "Молотковые сгибания на скамье Скотта", "Молот Скотта", "Hammer preacher curl", "Scott hammer curl",
        support = PREACHER_BENCH,
    ),
    GymExercise(
        BARBELL, "Сгибание рук со штангой на скамье Скотта", "Barbell preacher curl", setOf(BICEPS, BRACHIALIS), 8..12,
        "• Настройте сиденье и стойки. Возьмите штангу хватом снизу на удобной ширине, прижмите плечи к подушке.\n• Согните руки без раскачки, удерживая запястья на одной линии с предплечьями.\n• Плавно опустите гриф без рывка и переразгибания локтей. После подхода верните штангу на стойки.",
        "• Adjust the seat and rack. Take a comfortable underhand grip and rest both upper arms on the pad.\n• Curl without rocking, keeping your wrists in line with your forearms.\n• Lower under control without forcing your elbows straight. Return the bar to the rack after the set.",
        "Бицепс со штангой на скамье Скотта", "Подъём штанги на скамье Скотта", "Scott barbell curl",
        support = PREACHER_BENCH,
    ),
)

val EXERCISE_PACK_7 = preacherBench.map { it.exercise }
internal val PREACHER_TECHNIQUE = preacherBench.associate { it.exercise.nameRu to it.technique }
